package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;
import Vystorm.vystorm_core.lang.Lang;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;

/** Loot storage of {@link TowerManager}: storing drops, the loot inventory and taking loot out. Server thread only unless a method says otherwise. */
final class TowerLoot {
    private final TowerManager t;

    TowerLoot(TowerManager t) { this.t = t; }

    private void onLootClick(InventoryClickEvent event, TowerLootHolder holder) {
        if (!(event.getWhoClicked() instanceof Player player)
                || !player.hasPermission("blockintegrations.towers") || !t.validTower(holder.key)
                || !t.mayAccess(player, t.towers.get(holder.key), TowerControls.Right.LOOT, false)) {
            event.setCancelled(true);
            event.getWhoClicked().closeInventory();
            return;
        }
        t.tasks.now(t::queueSave);
    }

    private void onLootDrag(org.bukkit.event.inventory.InventoryDragEvent event, TowerLootHolder holder) {
        if (!(event.getWhoClicked() instanceof Player player)
                || !player.hasPermission("blockintegrations.towers") || !t.validTower(holder.key)
                || !t.mayAccess(player, t.towers.get(holder.key), TowerControls.Right.LOOT, false)) {
            event.setCancelled(true);
            event.getWhoClicked().closeInventory();
            return;
        }
        t.tasks.now(t::queueSave);
    }

    private void onLootClose(org.bukkit.event.inventory.InventoryCloseEvent event, TowerLootHolder holder) {
        Tower tower = t.towers.get(holder.key);
        if (tower != null) {
            tower.setLootContents(event.getInventory().getContents());
            t.queueSave();
            t.plugin.structuresChanged(tower.owner());
        }
    }

    void collectNearbyPluginDrops(BlockKey key, Location deathLocation) {
        Tower tower = t.towers.get(key);
        if (tower == null || !t.validTower(key) || deathLocation.getWorld() == null) {
            return;
        }
        List<ItemStack> itemDrops = new ArrayList<>();
        int experience = 0;
        double dropRadius = t.nearbyPluginDropRadius;
        for (Entity entity : Places.nearby(Entity.class, deathLocation, dropRadius, dropRadius, dropRadius, null,
                () -> deathLocation.getWorld().getNearbyEntities(deathLocation, dropRadius, dropRadius, dropRadius))) {
            if (entity.getTicksLived() > 5) {
                continue;
            }
            // Von Spielern geworfene oder einem Spieler gehörende Items (z. B. Todesbeute) nie einsammeln.
            if (entity instanceof Item thrown && (thrown.getThrower() != null || thrown.getOwner() != null)) {
                continue;
            }
            if (entity instanceof Item item) {
                itemDrops.add(item.getItemStack().clone());
                item.remove();
            } else if (entity instanceof ExperienceOrb orb) {
                if (BukkitFeatures.deathOrb(orb)) continue;
                experience = (int) Math.min(Integer.MAX_VALUE,
                        (long) experience + (long)Math.max(0, orb.getExperience()) * Math.max(1, BukkitFeatures.orbCount(orb)));
                orb.remove();
            }
        }
        if (!itemDrops.isEmpty()) {
            for (ItemStack rest : t.storeLoot(tower, itemDrops, false)) deathLocation.getWorld().dropItem(deathLocation, rest);
        }
        Block towerCore = t.loadedCore(key);
        if (towerCore == null || !t.eligiblePlayerNearby(tower, towerCore)) experience = 0;
        if (experience > 0) {
            tower.addStoredExperience(experience);
        }
        if (!itemDrops.isEmpty() || experience > 0) {
            t.queueSave();
        }
    }

    /** {@code looting}: Bonus nur auf echte Mob-Drops, nie auf eingesammelte Plugin-Drops. */
    java.util.Collection<ItemStack> storeLoot(Tower tower, List<ItemStack> drops, boolean looting) {
        if (drops.isEmpty()) {
            return List.of();
        }
        List<ItemStack> copies = new ArrayList<>();
        int lootingLevel = looting ? t.activeLevel(tower, TowerUpgrade.LOOTING) : 0;
        for (ItemStack drop : drops) {
            if (drop != null && !drop.getType().isAir() && drop.getAmount() > 0) {
                copies.add(drop.clone());
                if (lootingLevel > 0 && drop.getMaxStackSize() > 1) {
                    int bonus = TowerLooting.bonusAmount(lootingLevel,
                            ThreadLocalRandom.current().nextDouble());
                    if (bonus > 0) {
                        ItemStack bonusDrop = drop.clone();
                        bonusDrop.setAmount(bonus);
                        copies.add(bonusDrop);
                    }
                }
            }
        }
        if (!copies.isEmpty()) {
            var overflow = lootInventory(tower).addItem(copies.toArray(ItemStack[]::new)).values();
            if (!overflow.isEmpty()) {
                t.rejectedLoot.putIfAbsent(tower.key, overflow.iterator().next().clone());
                notifyLootFull(tower);
            }
            return overflow;
        }
        return List.of();
    }

    boolean waitingForLoot(Tower tower) { return t.pauseWhenLootFull && lootBlocked(tower); }

    boolean lootBlocked(Tower tower) {
        ItemStack rejected = t.rejectedLoot.get(tower.key);
        ItemStack[] contents = currentLoot(tower);
        if (rejected != null) {
            for (ItemStack slot : contents) {
                if (slot == null || slot.getType().isAir() || slot.isSimilar(rejected) && slot.getAmount() < slot.getMaxStackSize()) {
                    t.rejectedLoot.remove(tower.key);
                    break;
                }
            }
            if (t.rejectedLoot.containsKey(tower.key)) return true;
        }
        return TowerLootCapacity.isFull(contents);
    }

    void notifyLootFull(Tower tower) {
        Player owner = tower.owner() == null ? null : Bukkit.getPlayer(tower.owner());
        if (owner == null) return;
        if (!t.lootFullNotices.add(tower.key)) return;
        BlockKey key = tower.key;
        Lang lang = t.plugin.lang();
        // Chat button and toast action (key Y) run the same checks at click time: tower complete, owner/admin, distance.
        java.util.function.Consumer<Player> openLoot = p -> {
            Tower current = t.towers.get(key);
            if (current == null || !t.validTower(key)) lang.send(p, "tower.not-complete");
            else if (t.ownsOrAdmin(p, current) && ChatLinks.near(t.plugin, p, key, "chat.too-far.tower")) openTowerLootFromDialog(p, key);
        };
        if (t.plugin.client() != null && t.plugin.client().lootFull(owner, tower.type, openLoot)) return;
        Component message = lang.component(owner, "tower.loot-full", "name", t.plainName(owner, tower.type));
        Location location = ChatLinks.location(key);
        if (location != null) message = message.append(t.plugin.core().message().chat().location(location)).append(Component.space());
        t.plugin.core().compat().platform().sendMessage(owner, message.append(t.plugin.core().message().chat().button(lang.plain(owner, "tower.loot-button"),
                lang.plain(owner, "tower.loot-hover"), openLoot::accept)));
    }

    /** Loot chest contents: the open chest if a player has it open, else the stored contents. */
    ItemStack[] currentLoot(Tower tower) {
        Inventory open = t.lootInventories.get(tower.key);
        return open != null ? open.getContents() : tower.lootContents(lootSize(tower));
    }

    /** Loot chest items for the web page. */
    com.google.gson.JsonArray lootItems(Tower tower) {
        com.google.gson.JsonArray items = new com.google.gson.JsonArray();
        ItemStack[] loot = currentLoot(tower);
        for (int slot = 0; slot < loot.length; slot++) {
            ItemStack item = loot[slot];
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) items.add(WebJson.item(t.plugin.core().compat().platform(), slot, item));
        }
        return items;
    }

    /**
     * Why the player cannot take loot from the web page right now (a language key), or {@code null} if he can. Same
     * rules as the loot chat button: towers permission, owner or admin, complete tower and within
     * {@link ChatLinks#REMOTE_RANGE} blocks of it.
     */
    String lootBlocker(Player player, Tower tower) {
        if (player == null) return "web.loot.offline";
        if (!player.hasPermission("blockintegrations.towers") || !t.webAccess(player, tower)) return "web.error.not-yours";
        if (!t.validTower(tower.key)) return "web.loot.not-loaded";
        if (!TowerManager.near(player, tower.key)) return "web.loot.too-far";
        return null;
    }

    /**
     * Moves loot into the player's inventory on the server thread, through the same shared chest inventory the in-game
     * viewers use (their view updates at once). {@code slot < 0} takes everything that fits. For one slot the item must
     * still be what the page showed ({@code material}/{@code amount}), otherwise nothing moves. Items that do not fit
     * stay in the chest.
     */
    TowerManager.LootTake takeLoot(Player player, BlockKey key, int slot, String material, int amount) {
        Tower tower = t.towers.get(key);
        if (tower == null) return new TowerManager.LootTake("web.error.unknown", false, 0, false);
        String blocker = t.lootBlocker(player, tower);
        if (blocker != null) return new TowerManager.LootTake(blocker, false, 0, false);
        Inventory chest = lootInventory(tower);
        List<Integer> slots = new ArrayList<>();
        if (slot < 0) {
            for (int i = 0; i < chest.getSize(); i++) slots.add(i);
        } else {
            ItemStack shown = slot < chest.getSize() ? chest.getItem(slot) : null;
            if (shown == null || t.plugin.core().compat().platform().isEmpty(shown) || !shown.getType().name().equals(material) || shown.getAmount() != amount)
                return new TowerManager.LootTake(null, true, 0, false);
            slots.add(slot);
        }
        int moved = 0;
        boolean full = false;
        for (int index : slots) {
            ItemStack item = chest.getItem(index);
            if (item == null || t.plugin.core().compat().platform().isEmpty(item)) continue;
            int left = 0;
            for (ItemStack rest : player.getInventory().addItem(item.clone()).values()) left += rest == null ? 0 : rest.getAmount();
            moved += item.getAmount() - left;
            if (left <= 0) {
                chest.setItem(index, null);
            } else {
                ItemStack rest = item.clone();
                rest.setAmount(left);
                chest.setItem(index, rest);
                full = true;
                break;
            }
        }
        if (moved > 0) {
            tower.setLootContents(chest.getContents());
            t.queueSave();
            t.plugin.structuresChanged(tower.owner());
            t.lootSound(player);
        }
        return new TowerManager.LootTake(null, false, moved, full);
    }

    /** The loot chest is shared by all viewers, so its title is set per viewer after opening. */
    private void openLootMenu(Player player, Tower tower) {
        org.bukkit.inventory.InventoryView view = player.openInventory(lootInventory(tower));
        if (view != null) {
            try {
                PlatformAccess.title(view, t.plugin.lang().text(player, "tower.loot-title", "name", t.name(player, tower.type)));
            } catch (RuntimeException unsupported) {
                // Title stays in the server default language.
            }
        }
    }

    private Inventory lootInventory(Tower tower) {
        return t.lootInventories.computeIfAbsent(tower.key, ignored -> {
            TowerLootHolder holder = new TowerLootHolder(tower.key);
            Inventory inventory = t.plugin.core().gui().createInventory(t.plugin.host(), holder, null, lootSize(tower),
                    t.plugin.lang() == null ? tower.type.configKey
                            : t.plugin.lang().text(Bukkit.getConsoleSender(), "tower.loot-title", "name",
                            t.plugin.lang().component(Bukkit.getConsoleSender(), tower.type.nameKey()).colorIfAbsent(tower.type.color)),
                    new GuiCallbacks() {
                        @Override public void click(InventoryClickEvent event) { onLootClick(event, holder); }
                        @Override public void drag(org.bukkit.event.inventory.InventoryDragEvent event) { onLootDrag(event, holder); }
                        @Override public void close(org.bukkit.event.inventory.InventoryCloseEvent event) { onLootClose(event, holder); }
                    });
            holder.setInventory(inventory);
            inventory.setContents(tower.lootContents(lootSize(tower)));
            return inventory;
        });
    }

    void openTowerLootFromDialog(Player player, BlockKey key) {
        Tower tower = t.towers.get(key);
        if (tower != null && !t.mayAccess(player, tower, TowerControls.Right.LOOT, true)) return;
        if (tower == null || !t.validTower(key)) {
            t.plugin.lang().send(player, "tower.not-complete");
            return;
        }
        t.tasks.entity(player, () -> {
            if (player.isOnline() && player.hasPermission("blockintegrations.towers") && t.towers.get(key) == tower && t.validTower(key)
                    && t.mayAccess(player, tower, TowerControls.Right.LOOT, false)) {
                openLootMenu(player, tower);
            }
        });
    }

    void withdrawTowerExperience(Player player, BlockKey key) {
        Lang lang = t.plugin.lang();
        Tower tower = t.towers.get(key);
        if (tower != null && !t.mayAccess(player, tower, TowerControls.Right.LOOT, true)) return;
        if (tower == null || !t.validTower(key)) {
            player.closeInventory();
            lang.send(player, "tower.not-complete");
            return;
        }
        int payout = tower.withdrawStoredExperience();
        if (payout <= 0) {
            lang.send(player, "tower.no-xp");
            return;
        }
        t.plugin.core().player().giveExperience(player, payout);
        t.queueSave();
        t.plugin.structuresChanged(tower.owner());
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP,
                0.8F, 1.15F);
        lang.send(player, "tower.withdrawn", "xp", payout);
        t.openMenu(player, tower);
    }

    /** Konfigurierte Größe, aber nie kleiner als die schon belegten Plätze (kein Itemverlust beim Verkleinern). */
    int lootSize(Tower tower) {
        ItemStack[] stored = tower.lootContents(54);
        int last = -1;
        for (int slot = 0; slot < stored.length; slot++)
            if (stored[slot] != null && !stored[slot].getType().isAir()) last = slot;
        int needed = ((last + 1 + 8) / 9) * 9;
        return Math.max(t.lootInventorySize, Math.min(54, needed));
    }

    void closeAndSyncLootInventories() {
        for (Map.Entry<BlockKey, Inventory> entry : List.copyOf(t.lootInventories.entrySet())) {
            Tower tower = t.towers.get(entry.getKey());
            Inventory inventory = entry.getValue();
            if (tower != null) {
                tower.setLootContents(inventory.getContents());
            }
            t.plugin.core().gui().releaseInventory(inventory);
        }
        t.lootInventories.clear();
    }
}
