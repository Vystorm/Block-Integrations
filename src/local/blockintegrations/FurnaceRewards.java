package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Furnace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Smelting rewards of {@link FurnaceManager}: multi-smelt bonuses, extra XP and pending skill XP for offline owners. Server thread only unless a method says otherwise. */
final class FurnaceRewards {
    private final FurnaceManager fu;

    FurnaceRewards(FurnaceManager fu) { this.fu = fu; }

    boolean canAddBonus(Furnace furnace, ItemStack eventResult) {
        if (eventResult == null || eventResult.getType().isAir()
                || eventResult.getAmount() >= eventResult.getMaxStackSize()) {
            return false;
        }
        ItemStack stored = furnace.getInventory().getResult();
        if (stored == null || stored.getType().isAir()) {
            return eventResult.getAmount() + 1 <= eventResult.getMaxStackSize();
        }
        return stored.isSimilar(eventResult)
                && stored.getAmount() + eventResult.getAmount() + 1
                <= Math.min(stored.getMaxStackSize(), eventResult.getMaxStackSize());
    }

    int applyMultiSmelt(Furnace furnace, FurnaceSmeltEvent event) {
        int multiSmeltLevel = fu.level(furnace, FurnaceUpgrade.MULTISMELT);
        if (multiSmeltLevel <= 0) {
            return 0;
        }
        CookingRecipe<?> recipe = BukkitFeatures.recipe(event, furnace);
        if (recipe == null) {
            return 0;
        }

        FurnaceInventory inventory = furnace.getInventory();
        ItemStack source = inventory.getSmelting();
        ItemStack eventSource = event.getSource();
        ItemStack eventResult = event.getResult();
        ItemStack recipeResult = recipe.getResult();
        if (source == null || source.getType().isAir() || source.getAmount() <= 1
                || eventSource == null || !source.isSimilar(eventSource)
                || eventResult == null || eventResult.getType().isAir()
                || recipeResult == null || recipeResult.getType().isAir()
                || !eventResult.isSimilar(recipeResult)) {
            return 0;
        }

        ItemStack storedOutput = inventory.getResult();
        if (storedOutput != null && !storedOutput.getType().isAir()
                && !storedOutput.isSimilar(eventResult)) {
            return 0;
        }
        int storedOutputAmount = storedOutput == null || storedOutput.getType().isAir()
                ? 0 : storedOutput.getAmount();
        int maximumStackSize = storedOutput == null || storedOutput.getType().isAir()
                ? eventResult.getMaxStackSize()
                : Math.min(storedOutput.getMaxStackSize(), eventResult.getMaxStackSize());
        FurnaceMultiSmelt.Plan plan = FurnaceMultiSmelt.plan(multiSmeltLevel,
                source.getAmount(), storedOutputAmount, eventResult.getAmount(),
                recipeResult.getAmount(), maximumStackSize);
        if (plan.additionalInputs() <= 0) {
            return 0;
        }

        // Replacing the source stack detaches Purpur's original stack reference.
        // Therefore this handler consumes the complete batch, including the one
        // base item that vanilla would otherwise remove after the event.
        int remainingAmount = source.getAmount() - plan.additionalInputs() - 1;
        if (remainingAmount <= 0) {
            inventory.setSmelting(null);
        } else {
            ItemStack remainingSource = source.clone();
            remainingSource.setAmount(remainingAmount);
            inventory.setSmelting(remainingSource);
        }

        ItemStack combinedResult = eventResult.clone();
        combinedResult.setAmount(eventResult.getAmount() + plan.additionalOutput());
        event.setResult(combinedResult);

        return plan.additionalInputs();
    }

    void scheduleAdditionalExperience(Furnace furnace, FurnaceSmeltEvent event,
            int additionalInputs) {
        BlockKey key = BlockKey.of(furnace.getBlock());
        UUID owner = fu.fixedOwner(furnace);
        var recipe = BukkitFeatures.recipe(event, furnace);
        if (recipe == null) {
            return;
        }
        int xpBoostLevel = fu.level(furnace, FurnaceUpgrade.XP_BOOST);
        double vanillaExperience = FurnaceExperienceBoost.additionalExperience(
                recipe.getExperience(), additionalInputs,
                xpBoostLevel, fu.xpBoostPerLevel);
        // Vystorm Skills gibt für diese Öfen kein Entnahme-XP; die Grund-XP jedes Items kommt daher von hier.
        Material result = event.getResult().getType();
        String discipline = SkillsBridge.discipline(furnace.getType(), result);
        double baseSkillExperience = SkillsBridge.furnaceXp(furnace.getType(), result);
        double skillExperience = baseSkillExperience * (1 + Math.max(0, additionalInputs))
                * FurnaceExperienceBoost.multiplier(xpBoostLevel, fu.xpBoostPerLevel);
        if (vanillaExperience <= 0.0D && skillExperience <= 0.0D) {
            return;
        }
        fu.tasks.region(furnace.getLocation(), () -> {
            if (event.isCancelled()) {
                return;
            }
            Furnace current = fu.loadedFurnace(key);
            if (current == null || owner == null || !owner.equals(fu.fixedOwner(current))) {
                return;
            }
            if (vanillaExperience > 0.0D) {
                PersistentDataContainer data = current.getPersistentDataContainer();
                Double stored = data.get(fu.experienceRemainderKey, PersistentDataType.DOUBLE);
                data.set(fu.experienceRemainderKey, PersistentDataType.DOUBLE,
                        (stored == null ? 0.0D : stored) + vanillaExperience);
                current.update(true, false);
            }
            queueSkillExperience(owner, discipline, skillExperience);
        });
    }

    private void queueSkillExperience(UUID owner, String discipline, double experience) {
        if (owner == null || !Double.isFinite(experience) || experience <= 0.0D) {
            return;
        }
        fu.pendingSkillExperience.merge(pendingKey(owner, discipline), experience, Double::sum);
        schedulePendingSkillSave();
        deliverPendingSkillExperience(owner);
    }

    private static String pendingKey(UUID owner, String discipline) {
        return PendingSkillXp.key(owner, discipline);
    }

    /** Skills XP is given on the owner's own thread (Folia); on Paper at once, as before. */
    void deliverPendingSkillExperience(UUID owner) {
        Player player = Bukkit.getPlayer(owner);
        if (player == null || !player.isOnline()) {
            return;
        }
        fu.tasks.runFor(player, () -> deliverPendingSkillExperience(owner, player));
    }

    void deliverPendingSkillExperience(UUID owner, Player player) {
        if (!player.isOnline()) return;
        String prefix = owner + ":";
        for (String key : new ArrayList<>(fu.pendingSkillExperience.keySet())) {
            if (!key.startsWith(prefix)) {
                continue;
            }
            double pending = fu.pendingSkillExperience.getOrDefault(key, 0.0D);
            int payable = FurnaceSkillExperience.payablePoints(pending);
            if (payable <= 0) {
                continue;
            }
            if (!SkillsBridge.award(player, key.substring(prefix.length()), payable)) {
                // Vystorm Skills noch nicht bereit (z. B. Login): später erneut.
                fu.tasks.later(100L, () -> deliverPendingSkillExperience(owner));
                return;
            }
            double remainder = FurnaceSkillExperience.remainder(pending, payable);
            if (remainder <= 0.0D) {
                fu.pendingSkillExperience.remove(key);
            } else {
                fu.pendingSkillExperience.put(key, remainder);
            }
        }
        schedulePendingSkillSave();
    }

    void loadPendingSkillExperience() {
        fu.pendingSkillExperience.clear();
        FurnaceManager.PendingState loaded = fu.pendingStore.load();
        if (fu.legacyPendingFile.isFile() && !fu.pendingStore.readOnly()) {
            if (!loaded.legacyImported()) {
                try {
                    Map<String, Double> merged = new HashMap<>(loaded.pending());
                    readLegacyPending(fu.legacyPendingFile).forEach((key, value) -> merged.merge(key, value, Double::sum));
                    FurnaceManager.PendingState imported = new FurnaceManager.PendingState(merged, true);
                    // Persist both the balance and marker before retiring its only other durable copy.
                    if (fu.pendingStore.saveChecked(imported)) loaded = imported;
                    else DebugMessages.mid("[BlockIntegrations/FurnaceManager] Legacy furnace XP was not imported; the source file stays available for retry.");
                } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
                    DebugMessages.mid("[BlockIntegrations/FurnaceManager] Could not read " + fu.legacyPendingFile.getName()
                            + "; it was left unchanged: " + failure.getMessage());
                }
            }
            if (loaded.legacyImported()
                    && !fu.legacyPendingFile.renameTo(new File(fu.legacyPendingFile.getPath() + ".migrated"))) {
                DebugMessages.mid("[BlockIntegrations/FurnaceManager] Could not archive " + fu.legacyPendingFile.getName()
                        + "; the saved import marker prevents duplicate XP.");
            }
        }
        fu.legacyPendingImported = loaded.legacyImported();
        for (Map.Entry<String, Double> entry : loaded.pending().entrySet()) {
            double experience = entry.getValue() == null ? 0.0D : entry.getValue();
            if (!Double.isFinite(experience) || experience <= 0.0D) continue;
            try {
                UUID.fromString(entry.getKey().substring(0, Math.max(0, entry.getKey().indexOf(':'))));
            } catch (IllegalArgumentException invalid) {
                DebugMessages.mid("[BlockIntegrations/FurnaceManager] Invalid pending XP entry: " + entry.getKey());
                continue;
            }
            fu.pendingSkillExperience.merge(entry.getKey(), experience, Double::sum);
        }
    }

    /** Strictly parses the old file without changing the live or persisted pending balances. */
    private Map<String, Double> readLegacyPending(File file)
            throws java.io.IOException, org.bukkit.configuration.InvalidConfigurationException {
        Map<String, Double> pending = new HashMap<>();
        YamlConfiguration storage = new YamlConfiguration();
        storage.load(file);
        if (storage.contains("pending") && !storage.isConfigurationSection("pending"))
            throw new java.io.IOException("pending must be a section");
        if (storage.getConfigurationSection("pending") == null) {
            return pending;
        }
        for (String key : storage.getConfigurationSection("pending").getKeys(false)) {
            double experience = storage.getDouble("pending." + key, 0.0D);
            if (!Double.isFinite(experience) || experience <= 0.0D) {
                continue;
            }
            try {
                UUID.fromString(key);
            } catch (IllegalArgumentException ignored) {
                DebugMessages.mid("[BlockIntegrations/FurnaceManager] Invalid entry in " + file.getName() + ": " + key);
                continue;
            }
            pending.merge(key + ":smelting", experience, Double::sum);
        }
        return pending;
    }

    private void schedulePendingSkillSave() {
        if (!fu.pendingSaveQueued.compareAndSet(false, true)) {
            return;
        }
        fu.tasks.later(20L, () -> {
            fu.pendingSaveQueued.set(false);
            savePendingSkillExperience();
        });
    }

    void savePendingSkillExperience() {
        Map<String, Double> pending = new java.util.TreeMap<>();
        for (Map.Entry<String, Double> entry : fu.pendingSkillExperience.entrySet()) {
            if (Double.isFinite(entry.getValue()) && entry.getValue() > 0.0D) {
                pending.put(entry.getKey(), entry.getValue());
            }
        }
        fu.pendingStore.save(new FurnaceManager.PendingState(pending, fu.legacyPendingImported));
    }
}
