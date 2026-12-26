package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.eventRegulator.ProtectionProbe;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.Directional;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.block.*;
import org.bukkit.event.enchantment.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.persistence.PersistentDataType;

final class UtilityUpgradeManager {
    private static final String UPGRADE = "blockintegrations.utility.upgrade";
    private static final String PICKUP = "blockintegrations.spawners.pickup";
    final BlockIntegrations plugin;
    final TaskGroup tasks;
    private final NamespacedKey levelKey, ownerKey;
    private final GuardBees guards;
    private record Pickup(BlockBreakEvent event, ItemStack item) {}
    private final Map<BlockKey, Pickup> pendingBreaks = new java.util.concurrent.ConcurrentHashMap<>();
    private record TableOffer(BlockKey table, ItemStack item, int tier, int vanillaCost, int cost,
                              Enchantment hint, int vanillaLevel, int shownLevel) {}
    private final Map<Player, TableOffer> offers = java.util.Collections.synchronizedMap(new WeakHashMap<>());

    UtilityUpgradeManager(BlockIntegrations plugin) {
        this.plugin = plugin;
        tasks = plugin.core().tasks().of(plugin.host(), "BlockIntegrations/UtilityUpgrades");
        levelKey = new NamespacedKey(plugin.host(), "utility-tier");
        ownerKey = new NamespacedKey(plugin.host(), "utility-owner");
        guards = new GuardBees(this);
    }

    void start() {
        var stages = plugin.core().priority().stages();
        stages.handle(plugin.host(), PlayerInteractEvent.class, EventStage.ACT, this::interact);
        stages.handle(plugin.host(), BlockDispenseEvent.class, EventStage.ACT, this::dispense);
        stages.handle(plugin.host(), PrepareItemEnchantEvent.class, EventStage.ACT, this::prepare);
        stages.handle(plugin.host(), EnchantItemEvent.class, EventStage.ACT, this::enchant);
        stages.handle(plugin.host(), BlockBreakEvent.class, EventStage.ACT, this::mine);
        stages.handle(plugin.host(), BlockPlaceEvent.class, EventStage.ACT, this::place);
        guards.start();
    }

    void stop() {
        tasks.close();
        Map.copyOf(pendingBreaks).forEach(this::finishPickup);
        guards.stop();
    }

    int tier(Block block, UtilityUpgrade path) {
        if (block == null || !Places.readable(block.getWorld(), block.getX() >> 4, block.getZ() >> 4)
                || UtilityUpgrade.forBlock(block.getType()) != path || !plugin.on(path.feature)) return 0;
        return level((TileState) block.getState());
    }

    private int level(TileState state) {
        return Math.clamp(state.getPersistentDataContainer().getOrDefault(levelKey, PersistentDataType.INTEGER, 0), 0, UtilityUpgrade.MAX_TIER);
    }

    private String owner(TileState state) {
        return state.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
    }

    private boolean mayManage(Player player, Block block) {
        String owner = owner((TileState) block.getState());
        return owner == null || owner.equals(player.getUniqueId().toString()) || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION);
    }

    boolean region(Location from, Location to) {
        var regions = plugin.core().area().regions();
        return TrapManager.allowedRegion(regions, from, to)
                && regions.at(from).stream().noneMatch(r -> Boolean.FALSE.equals(r.flags().get("build")))
                && (from.equals(to) || regions.at(to).stream().noneMatch(r -> Boolean.FALSE.equals(r.flags().get("build"))));
    }

    private boolean nearby(Player p, Block b) {
        return p.isOnline() && p.getWorld().equals(b.getWorld()) && p.getLocation().distanceSquared(b.getLocation().add(.5,.5,.5)) <= 64;
    }

    private void interact(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || !player.isSneaking()
                || event.useInteractedBlock() == Event.Result.DENY || VanillaClicks.leaveToVanilla(event)) return;
        UtilityUpgrade path = UtilityUpgrade.forBlock(block.getType());
        if (path == null || !plugin.on(path.feature) || !player.hasPermission(UPGRADE)) return;
        if (!mayManage(player, block) || !region(block.getLocation(), block.getLocation()) || !plugin.core().priority().probe().mayPlace(player, block, block.getType())) return;
        event.setCancelled(true);
        int level = tier(block, path);
        String name = plugin.lang().plain(player, path.feature.label());
        var body = new ArrayList<DialogBody>();
        body.add(DialogBody.plainMessage(plugin.lang().component(player, path.feature.description())));
        body.add(DialogBody.plainMessage(plugin.lang().component(player, "workstation.level", "upgrade", name, "level", level, "max", UtilityUpgrade.MAX_TIER)));
        if (path == UtilityUpgrade.SPAWNER && level > 0) {
            var spawner = (CreatureSpawner) block.getState();
            body.add(DialogBody.plainMessage(plugin.lang().component(player, "spawner-delay", "ticks", spawner.getDelay())));
        }
        List<DialogButton> buttons = level == UtilityUpgrade.MAX_TIER ? List.of() : List.of(new DialogButton(
                plugin.lang().component(player, "upgrade.button", "upgrade", name, "next", level + 1, "cost", path.cost(level)), (p, response) -> {
                    UpgradeResult result = purchase(p, block, path, level);
                    String message = switch (result.outcome()) {
                        case DONE -> "upgraded";
                        case CHANGED -> "changed";
                        case NEED_XP -> "need-xp";
                        case STORAGE -> "unavailable";
                        default -> "denied";
                    };
                    plugin.lang().send(p, "workstation." + message);
                }));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(plugin.lang().component(player, path.feature.label()),
                body, List.of(), buttons, p -> nearby(p, block), () -> {}, BlockIntegrations.CLOSE_LABEL, 1));
    }

    UpgradeResult purchase(Player player, Block block, UtilityUpgrade path, int expected) {
        if (!player.hasPermission(UPGRADE)) return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        if (!nearby(player, block) || !plugin.on(path.feature) || UtilityUpgrade.forBlock(block.getType()) != path
                || !mayManage(player, block)) return UpgradeResult.of(UpgradeResult.Outcome.DENIED);
        if (!region(block.getLocation(), block.getLocation()) || !plugin.core().priority().probe().mayPlace(player, block, block.getType()))
            return UpgradeResult.of(UpgradeResult.Outcome.AREA_DENIED);
        TileState state = (TileState) block.getState();
        if (level(state) != expected || expected >= UtilityUpgrade.MAX_TIER) return UpgradeResult.of(UpgradeResult.Outcome.CHANGED);
        int cost = path.cost(expected);
        boolean paid = player.getGameMode() != GameMode.CREATIVE;
        if (paid && !plugin.core().player().withdrawExperience(player, cost)) return UpgradeResult.of(UpgradeResult.Outcome.NEED_XP);
        if (owner(state) == null) state.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, player.getUniqueId().toString());
        state.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER, expected + 1);
        if (state.update(false, false)) {
            if (path == UtilityUpgrade.HIVE) guards.remember(block);
            player.playSound(block.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.6f, 1f);
            return new UpgradeResult(UpgradeResult.Outcome.DONE, expected + 1, cost);
        }
        if (paid) plugin.core().player().depositExperience(player, cost);
        return UpgradeResult.of(UpgradeResult.Outcome.STORAGE);
    }

    void dispense(BlockDispenseEvent event) {
        Block block = event.getBlock();
        Material crop = UtilityUpgrade.crop(tier(block, UtilityUpgrade.PLANTER), event.getItem().getType());
        if (crop == null || event.getItem().hasItemMeta()) return;
        var face = ((Directional) block.getBlockData()).getFacing();
        if (!Places.readable(block.getWorld(), (block.getX() + face.getModX()) >> 4, (block.getZ() + face.getModZ()) >> 4)) return;
        Block target = block.getRelative(face);
        if (!farmland(target)) return;
        ItemStack seed = event.getItem().clone();
        seed.setAmount(1);
        event.setCancelled(true);
        // Bukkit restores its selected stack after a cancelled dispense. Consume one live seed after that.
        tasks.region(block.getLocation(), () -> {
            if (!event.isCancelled() || UtilityUpgrade.crop(tier(block, UtilityUpgrade.PLANTER), seed.getType()) != crop
                    || !((Directional) block.getBlockData()).getFacing().equals(face)
                    || !Places.readable(target.getWorld(), target.getX() >> 4, target.getZ() >> 4) || !farmland(target)) return;
            Dispenser dispenser = (Dispenser) block.getState();
            String id = owner(dispenser);
            Player actor = id == null ? null : Bukkit.getPlayer(UUID.fromString(id));
            if (actor == null || !region(block.getLocation(), target.getLocation()) || !plugin.core().priority().probe().mayPlace(actor, block, block.getType())
                    || !plugin.core().priority().probe().mayPlace(actor, target, seed.getType())) return;
            if (dispenser.getInventory().removeItem(seed).isEmpty()) target.setType(crop);
        });
    }

    private static boolean farmland(Block target) {
        return target.isEmpty() && target.getY() > target.getWorld().getMinHeight()
                && target.getRelative(BlockFace.DOWN).getType() == Material.FARMLAND;
    }

    void prepare(PrepareItemEnchantEvent event) {
        offers.remove(event.getEnchanter());
        Block table = event.getEnchantBlock();
        int tier = tier(table, UtilityUpgrade.TABLE);
        if (tier == 0 || !region(table.getLocation(), table.getLocation())) return;
        var offer = event.getOffers()[2];
        if (offer == null) return;
        int vanilla = offer.getCost();
        int cost = UtilityUpgrade.offer(vanilla, tier, extraShelves(table, tier));
        if (cost == vanilla) return;
        int originalLevel = offer.getEnchantmentLevel();
        int shown = enchantLevel(offer.getEnchantment(), originalLevel, cost, tier);
        offers.put(event.getEnchanter(), new TableOffer(BlockKey.of(table), event.getItem().clone(), tier, vanilla,
                cost, offer.getEnchantment(), originalLevel, shown));
        offer.setCost(cost);
        offer.setEnchantmentLevel(shown);
    }

    private int extraShelves(Block table, int tier) {
        int radius = 2 + tier, shelves = 0;
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            if (Math.max(Math.abs(x), Math.abs(z)) <= 2 || !Places.readable(table.getWorld(), (table.getX()+x)>>4,(table.getZ()+z)>>4)) continue;
            for (int y = 0; y <= 1; y++) {
                if (table.getY()+y < table.getWorld().getMaxHeight() && table.getRelative(x,y,z).getType() == Material.BOOKSHELF) shelves++;
            }
        }
        return shelves;
    }

    private int enchantLevel(Enchantment enchantment, int vanilla, int cost, int tier) {
        if (!plugin.on(Feature.OVERENCHANT) || cost <= 30) return vanilla;
        int cap = plugin.getConfig().getInt("enchanting-tables.caps." + enchantment.getKey(), enchantment.getMaxLevel() + tier);
        return Math.min(Math.clamp(cap, 1, 255), vanilla + tier);
    }

    void enchant(EnchantItemEvent event) {
        TableOffer offer = offers.get(event.getEnchanter());
        if (offer == null || event.whichButton() != 2) return;
        Block table = event.getEnchantBlock();
        if (!offer.table().equals(BlockKey.of(table)) || offer.cost() != event.getExpLevelCost()
                || !offer.item().isSimilar(event.getItem()) || !offer.hint().equals(event.getEnchantmentHint())) return;
        int tier = tier(table, UtilityUpgrade.TABLE);
        if (tier != offer.tier() || !region(table.getLocation(), table.getLocation())
                || UtilityUpgrade.offer(offer.vanillaCost(), tier, extraShelves(table, tier)) != offer.cost()
                || enchantLevel(offer.hint(), offer.vanillaLevel(), offer.cost(), tier) != offer.shownLevel()) {
            event.setCancelled(true);
            return;
        }
        // Vanilla rolls again at the raised cost and can return an empty list above 30.
        // Honour the shown enchantment and retain compatible extra results from the new roll.
        var enchants = event.getEnchantsToAdd();
        enchants.keySet().removeIf(e -> !e.equals(offer.hint()) && e.conflictsWith(offer.hint()));
        enchants.replaceAll((e, v) -> enchantLevel(e, v, offer.cost(), tier));
        enchants.put(offer.hint(), offer.shownLevel());
    }

    void mine(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!UtilityUpgrade.portable(tier(block, UtilityUpgrade.SPAWNER))) return;
        Player player = event.getPlayer();
        if (!player.hasPermission(PICKUP) || !mayManage(player, block) || !region(block.getLocation(), block.getLocation())) {
            event.setCancelled(true);
            return;
        }
        if (!event.isDropItems() || player.getGameMode() == GameMode.CREATIVE) return;
        BlockKey key = BlockKey.of(block);
        if (pendingBreaks.containsKey(key)) { event.setCancelled(true); return; }
        Pickup pickup = new Pickup(event, pack((CreatureSpawner) block.getState()));
        pendingBreaks.put(key, pickup);
        event.setDropItems(false);
        event.setExpToDrop(0);
        tasks.region(block.getLocation(), () -> finishPickup(key, pickup));
    }

    private void finishPickup(BlockKey key, Pickup pickup) {
        BlockBreakEvent event = pickup.event();
        Block block = event.getBlock();
        if (!pendingBreaks.remove(key, pickup) || event.isCancelled() || event.isDropItems() || block.getType() == Material.SPAWNER) return;
        block.getWorld().dropItemNaturally(block.getLocation(), pickup.item());
        plugin.getLogger().info("Portable spawner mined by " + event.getPlayer().getUniqueId() + " at " + key.serialize());
    }

    static ItemStack pack(CreatureSpawner spawner) {
        ItemStack stack = new ItemStack(Material.SPAWNER);
        BlockStateMeta meta = (BlockStateMeta) stack.getItemMeta();
        meta.setBlockState(spawner);
        stack.setItemMeta(meta);
        return stack;
    }

    void place(BlockPlaceEvent event) {
        if (event instanceof ProtectionProbe || !event.canBuild()) return;
        Block block = event.getBlockPlaced();
        if (UtilityUpgrade.forBlock(block.getType()) == UtilityUpgrade.HIVE) {
            // A hive carried with its tile data can move to a previously unmarked chunk.
            tasks.region(block.getLocation(), () -> {
                if (!event.isCancelled() && Places.readable(block.getWorld(), block.getX() >> 4, block.getZ() >> 4)
                        && block.getState() instanceof Beehive hive && level(hive) > 0) guards.remember(block);
            });
            return;
        }
        if (block.getType() != Material.SPAWNER || !(event.getItemInHand().getItemMeta() instanceof BlockStateMeta meta)
                || !meta.hasBlockState() || !(meta.getBlockState() instanceof CreatureSpawner source)
                || !UtilityUpgrade.portable(level(source))) return;
        if (!plugin.on(Feature.SPAWNER) || !event.getPlayer().hasPermission(PICKUP) || event.getPlayer().getGameMode() == GameMode.CREATIVE
                || !region(block.getLocation(), block.getLocation())) {
            event.setCancelled(true);
            return;
        }
        CreatureSpawner placed = (CreatureSpawner) block.getState();
        restore(source, placed);
        if (!placed.update(false, false)) event.setCancelled(true);
    }

    static void restore(CreatureSpawner source, CreatureSpawner dest) {
        dest.setSpawnedType(source.getSpawnedType());
        var entity = source.getSpawnedEntity();
        if (entity != null) dest.setSpawnedEntity(entity);
        // Setting the current entity clears weighted spawn entries in CraftBukkit.
        dest.setPotentialSpawns(source.getPotentialSpawns());
        dest.setMinSpawnDelay(0);
        dest.setMaxSpawnDelay(source.getMaxSpawnDelay());
        dest.setMinSpawnDelay(source.getMinSpawnDelay());
        dest.setSpawnCount(source.getSpawnCount());
        dest.setSpawnRange(source.getSpawnRange());
        dest.setMaxNearbyEntities(source.getMaxNearbyEntities());
        dest.setRequiredPlayerRange(source.getRequiredPlayerRange());
        dest.setDelay(source.getDelay());
        source.getPersistentDataContainer().copyTo(dest.getPersistentDataContainer(), true);
    }
}
