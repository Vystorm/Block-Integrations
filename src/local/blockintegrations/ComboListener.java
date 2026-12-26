package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.eventRegulator.ProtectionProbe;
import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import Vystorm.vystorm_core.lang.Lang;

/** Stage handlers of {@link ComboManager} (registered in its handleBlockEvents/handleSharedEvents): placing, breaking and clicking machines, damage and death notes. Server thread only. */
final class ComboListener {
    private final ComboManager m;

    ComboListener(ComboManager m) { this.m = m; }

    void protectPortableDrop(BlockBreakEvent event) {
        if (!m.tracking || event.isCancelled() || event.getPlayer().isSneaking()) return;
        Material type = event.getBlock().getType();
        if (!ComboType.BOOSTER.isControl(type)) return;
        Combo combo = m.combos.get(BlockKey.of(event.getBlock()));
        if (combo == null || !combo.type.isControl(type) || event.getPlayer().getInventory().getItemInMainHand()
                .containsEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH)) return;
        for (ComboUpgrade path : ComboUpgrade.values()) if (combo.level(path) > 0) {
            event.setCancelled(true);
            m.plugin.lang().send(event.getPlayer(), "break-upgraded");
            return;
        }
    }

    /** Stage ADJUST, registered in {@link #handleBlockEvents}. */
    public void onHealBlockPlace(BlockPlaceEvent event) {
        if (event instanceof ProtectionProbe) return; // test placement, nothing was placed
        if (m.tracking && flags(m.plugin) != PluginFlags.NONE) {
            Block placed = event.getBlockPlaced();
            for (int up = 0; up <= 2; up++) {
                Block control = up == 0 ? placed : placed.getRelative(0, up, 0);
                ComboType type = ComboType.detect(control);
                if (type != null && up < type.height && m.typeEnabled(type) && !flags(m.plugin).tell(Key.COMBOS, event.getPlayer(), control.getLocation())) {
                    event.setCancelled(true);
                    return;
                }
            }
            PortableBlockData.State portable = m.plugin.portableBlocks().read(event.getItemInHand());
            if (portable != null && portable.kind().equals("combo") && !flags(m.plugin).tell(Key.COMBOS, event.getPlayer(), placed.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
        if (!m.healEnabled) {
            return;
        }
        Block control = m.ticks().completedHealControl(event.getBlockPlaced());
        if (control == null || !flags(m.plugin).allowed(Key.HEAL_BLOCK, control.getLocation()) || !m.ticks().hasNearbyHealBlock(control)) {
            return;
        }
        event.setCancelled(true);
        m.plugin.lang().send(event.getPlayer(), "combo.heal-too-close", "distance", m.healMinimumDistance);
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event instanceof ProtectionProbe) return; // test placement, nothing was placed
        if (!m.tracking || event.isCancelled() || !event.canBuild()) {
            return;
        }
        ItemStack placedItem = event.getItemInHand().clone();
        UUID worldId = event.getBlockPlaced().getWorld().getUID();
        int x = event.getBlockPlaced().getX();
        int y = event.getBlockPlaced().getY();
        int z = event.getBlockPlaced().getZ();
        UUID playerId = event.getPlayer().getUniqueId();
        BlockKey placedKey = BlockKey.of(event.getBlockPlaced());
        Combo previous = m.combos.get(placedKey);
        Combo restored = restorePortable(event.getBlockPlaced(), placedItem);
        m.tasks.region(event.getBlockPlaced().getLocation(), () -> {
            World world = Bukkit.getWorld(worldId);
            Player player = Bukkit.getPlayer(playerId);
            if (event.isCancelled() || !event.canBuild()) {
                if (restored != null && m.combos.remove(placedKey, restored)) {
                    if (previous != null) m.combos.put(placedKey, previous);
                    m.queueSave();
                }
                return;
            }
            if (world == null) return;
            for (int up = 0; up <= 2; up++) {
                Block candidate = world.getBlockAt(x, y + up, z);
                ComboType detected = ComboType.detect(candidate);
                if (detected == null) {
                    continue;
                }
                BlockKey comboKey = BlockKey.of(candidate);
                boolean created = !m.combos.containsKey(comboKey);
                if (!m.typeEnabled(detected)) return;
                if (created && detected == ComboType.WARP_PAD && player != null && m.warps().warpLimitReached(player)) {
                    m.plugin.lang().send(player, "combo.warp-pad.limit", "max", m.warpMaxPerPlayer);
                    return;
                }
                if (created && player != null && (detected.fuelMachine() && m.fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && m.liftGripper.limitReached(player, detected))) {
                    m.plugin.lang().send(player, "fuel-machines.limit", "name", m.plugin.lang().plain(player, detected.nameKey()),
                            "max", detected.liftOrGripper() ? m.liftGripper.limit(detected) : m.fuelMachines.limit(detected));
                    return;
                }
                if (created && player != null && detected.fuelMachine() && m.fuelMachines.refuseForming(player, detected, candidate)) return;
                Combo recognized = m.recognize(candidate);
                if (recognized != null && recognized.owner() == null && player != null) {
                    // Built (or moved here) by this player: he owns it on the web page.
                    recognized.owner(playerId);
                    if (recognized == restored && restored.type == ComboType.WARP_PAD) reviewGuests(player, restored, placedItem);
                    m.queueSave();
                    m.plugin.structuresChanged(playerId);
                }
                // announced only while the combo works and its menu has something to offer
                if (created && player != null && m.featureOn(detected) && (m.enabled || m.hasOwnMenu(detected))) {
                    Lang lang = m.plugin.lang();
                    m.plugin.core().compat().platform().sendMessage(player, lang.component(player, "combo.recognized",
                                    "name", lang.plain(player, detected.nameKey()))
                            .append(m.plugin.core().message().chat().button(lang.plain(player, "chat.upgrades"),
                                    lang.plain(player, "chat.upgrades-hover"),
                                    p -> m.menus().openComboFromChat(p, comboKey))));
                }
                return;
            }
        });
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockBreak(BlockBreakEvent event) {
        if (!m.tracking || event.isCancelled()) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Combo broken = m.combos.get(key);
        if (broken == null) return;
        m.tasks.region(event.getBlock().getLocation(), () -> {
            if (!event.isCancelled() && m.combos.remove(key, broken)) {
                m.harvesterStore().spillContents(broken);
                m.queueSave();
                m.plugin.structuresChanged(broken.owner());
            }
        });
    }

    private void reviewGuests(Player player, Combo pad, ItemStack item) {
        if (!player.getUniqueId().toString().equals(m.plugin.portableBlocks().setting(item, "sharing_owner"))) return;
        boolean makePublic = Boolean.parseBoolean(m.plugin.portableBlocks().setting(item, "pad_public"));
        String ids = m.plugin.portableBlocks().setting(item, "pad_guests");
        if (ids == null || ids.length() > WarpPads.MAX_GUESTS * 37) return;
        java.util.Set<UUID> guests = new java.util.LinkedHashSet<>();
        try { if (!ids.isEmpty()) for (String id : ids.split(",")) guests.add(UUID.fromString(id)); }
        catch (IllegalArgumentException invalid) { return; }
        if (guests.size() > WarpPads.MAX_GUESTS || guests.isEmpty() && !makePublic) return;
        List<String> details = new ArrayList<>(guests.stream().map(ComboWarps::ownerName).toList());
        if (makePublic) details.add(m.plugin.lang().plain(player, "combo.warp-pad.public.now-public", "name", m.warpName(player, pad)));
        m.plugin.confirm(player, "combo.warp-pad.name", m.plugin.lang().component(player, "restore-sharing", "details", String.join(", ", details)),
                p -> m.validCombo(pad.key) == pad && p.getUniqueId().equals(pad.owner()) && p.hasPermission("blockintegrations.combos")
                        && pad.padGuests().isEmpty() && !pad.publicPad() && flags(m.plugin).allowed(Key.WARP_PADS, p, m.loadedControl(pad.key).getLocation()), p -> {
                    pad.padGuests().addAll(guests);
                    if (makePublic) m.setPadPublic(p, pad.key, true);
                    m.queueSave();
                }, p -> {});
    }

    private Combo restorePortable(Block control, ItemStack item) {
        PortableBlockData.State state = m.plugin.portableBlocks().read(item);
        if (state == null || !state.kind().equals("combo") || state.material() != control.getType()) return null;
        ComboType type = ComboType.byConfigKey(state.type());
        if (type == null || !type.isControl(control.getType())) return null;
        Map<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) levels.put(upgrade, state.levels().getOrDefault(upgrade.configKey, 0));
        BlockKey key = BlockKey.of(control);
        Combo restored = new Combo(key, type, levels, 10);
        if (type == ComboType.HARVESTER) restored.harvestProfile(HarvestProfile.parse(m.plugin.portableBlocks().setting(item, "harvest_profile")));
        if (type == ComboType.WARP_PAD) restored.name(WarpPads.cleanName(m.plugin.portableBlocks().setting(item, "pad_name")));
        m.combos.put(key, restored);
        m.queueSave();
        DebugMessages.low("[ComboManager] Moved combination restored: " + type.configKey);
        return restored;
    }

    /** Stage PROTECT: a public pad (lodestone or the crying obsidian under it) is broken only by its owner or an admin. */
    public void onPublicPadBreak(BlockBreakEvent event) {
        if (!m.warpPadsEnabled || !m.warpPublicOn || event.isCancelled()) return;
        Block block = event.getBlock();
        Combo pad = m.combos.get(BlockKey.of(block));
        if (pad == null || pad.type != ComboType.WARP_PAD) pad = block.getType() == Material.CRYING_OBSIDIAN
                ? m.combos.get(BlockKey.of(block.getRelative(0, 1, 0))) : null;
        if (pad == null || pad.type != ComboType.WARP_PAD) return;
        Player player = event.getPlayer();
        if (WarpPads.mayBreak(player.getUniqueId(), pad.owner(), player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), m.isPublic(pad))) return;
        event.setCancelled(true);
        m.plugin.lang().send(player, "combo.warp-pad.public.protected", "owner", ComboWarps.ownerName(pad.owner()));
    }
    /** Stage OBSERVE, registered in handleSharedEvents. */
    public void onPlayerDamaged(EntityDamageEvent event) {
        if (m.healEnabled && event.getEntity() instanceof Player player && event.getFinalDamage() > 0.0D) {
            m.lastDamageTick.put(player.getUniqueId(), (long) Places.tick(m.plugin));
        }
    }

    /** Stage ACT, registered in handleSharedEvents. */
    public void onComboInteract(PlayerInteractEvent event) {
        if (VanillaClicks.leaveToVanilla(event)) return; // sneak + item in hand: vanilla places/uses it (2.47.0)
        if (m.harvesterStore().tryOpenStorageClick(event)) return;
        if (!m.tracking || event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !event.getPlayer().isSneaking() || event.getClickedBlock() == null) {
            return;
        }
        Block control = event.getClickedBlock();
        Combo registered = m.combos.get(BlockKey.of(control));
        if (registered == null && control.getType() == Material.SLIME_BLOCK) {
            control = SlimeFieldStructure.controlFor(control);
            if (control == null) return;
        }
        Player player = event.getPlayer();
        registered = m.combos.get(BlockKey.of(control));
        ComboType detected = registered == null ? null : registered.type;
        if (detected == null) {
            Material controlMaterial = control.getType();
            for (ComboType candidate : ComboType.values()) {
                if (candidate.isControl(controlMaterial)) {
                    detected = candidate;
                    break;
                }
            }
        }
        if (detected == null || !m.typeEnabled(detected)) return;
        // its own switch off, or combos.enabled off and the menu would only hold upgrades: the click stays vanilla
        if (!m.featureOn(detected) || !m.enabled && !m.hasOwnMenu(detected)) return;
        if (!player.hasPermission("blockintegrations.combos")) {
            if (registered != null || detected != ComboType.BOOSTER && !ComboManager.commonControl(detected)) {
                event.setCancelled(true);
                m.plugin.lang().send(player, "combo.no-use");
            }
            return;
        }
        if (!detected.matches(control)) {
            // Ice and slime blocks are common materials, so an unregistered candidate needs
            // a second structural clue before we label it as a machine attempt.
            if (registered == null && (detected == ComboType.BOOSTER || detected == ComboType.LAUNCHER || ComboManager.commonControl(detected))
                    && !MachineDiagnostics.hasComboEvidence(detected, control)) return;
            event.setCancelled(true);
            if (registered != null && registered.owner() != null
                    && !player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)
                    && !player.getUniqueId().equals(registered.owner())) {
                m.plugin.lang().send(player, "combo.no-use");
                return;
            }
            m.menus().sendMachineDiagnostic(player, detected, MachineDiagnostics.combo(detected, control));
            return;
        }
        if (registered == null && !flags(m.plugin).tell(Key.COMBOS, player, control.getLocation())) return;
        if (detected == ComboType.XP_BURNER && !flags(m.plugin).tell(Key.XP_BURNER, player, control.getLocation())) return;
        event.setCancelled(true);
        if (registered == null && detected == ComboType.WARP_PAD && m.warps().warpLimitReached(player)) {
            m.plugin.lang().send(player, "combo.warp-pad.limit", "max", m.warpMaxPerPlayer);
            return;
        }
        if (registered == null && (detected.fuelMachine() && m.fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && m.liftGripper.limitReached(player, detected))) {
            m.plugin.lang().send(player, "fuel-machines.limit", "name", m.plugin.lang().plain(player, detected.nameKey()),
                    "max", detected.liftOrGripper() ? m.liftGripper.limit(detected) : m.fuelMachines.limit(detected));
            return;
        }
        if (registered == null && detected.fuelMachine() && m.fuelMachines.refuseForming(player, detected, control)) return;
        Combo combo = m.recognize(control);
        if (combo != null && combo.owner() == null && !m.plugin.core().priority().probe().mayPlace(player, control, control.getType())) {
            // Ownerless (built before 2.20.0, or an XP collector built before 2.29.0): only someone who could have built
            // it here takes it over, so nobody claims another player's collector (and its XP) by clicking it first.
            m.plugin.lang().send(player, "combo.claim-denied");
        } else if (combo != null && combo.owner() == null) {
            // Combos from before 2.20.0 have no builder: the first user takes them over (only for the web page).
            combo.owner(player.getUniqueId());
            m.queueSave();
            m.plugin.structuresChanged(player.getUniqueId());
            m.plugin.lang().send(player, "combo.claimed");
        }
        m.menus().showRange(player, control, combo);
        m.openMenu(player, combo);
    }

    /** A player's death drop is his: XP collectors leave the orbs around the death place alone for a while. Stage OBSERVE, registered in handleSharedEvents. */
    public void onPlayerDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        if (event.getDroppedExp() <= 0) return;
        Location at = event.getEntity().getLocation();
        m.deathOrbs.died(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(), System.currentTimeMillis());
        m.tasks.region(at, () -> BukkitFeatures.markDeathOrbs(at));
    }
}
