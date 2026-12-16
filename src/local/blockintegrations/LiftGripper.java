package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * The second batch of 2.51.0 machines.
 *
 * <p><b>Chain lift (items)</b>: a column of chains standing on a barrel; the first container above the top chain (chest,
 * barrel, hopper ...) is the target. Every trip takes up to "items per trip" items of one kind out of the barrel (only as
 * many as fit at the top right now) and delivers them after a delay that grows with the height. Nothing flies around as
 * item entities: the items are held by the plugin while they travel, a few particles climb the chain. A broken chain or
 * barrel sends the travelling items back into the barrel (or drops them at the barrel when it is full or gone).</p>
 *
 * <p><b>Mob gripper</b>: a lightning rod on a lodestone. Once a second it gives the hostile mobs within its radius a gentle
 * push toward itself (no teleport, upward push capped). Never players, villagers, traders, pets, named mobs, bosses,
 * mobs in a vehicle or on a lead; animals only when switched on; never mobs in a protected area it does not stand in.</p>
 */
final class LiftGripper implements Listener {
    /** Items on their way up one lift. */
    static final class Packet {
        final ItemStack items;
        final long arrival;
        final int height;

        Packet(ItemStack items, long arrival, int height) {
            this.items = items;
            this.arrival = arrival;
            this.height = height;
        }
    }

    static final class LiftState {
        final List<Packet> transit = new ArrayList<>();
        long nextTrip;
        int height;
        String status = "idle";
        long delivered;
    }

    private final BlockIntegrations plugin;
    private final ComboManager combos;
    private final TaskGroup tasks;
    private final Map<BlockKey, LiftState> lifts = new java.util.concurrent.ConcurrentHashMap<>();
    private long clock;
    /** Folia: each lift and gripper works on the thread of its chunk (inline on Paper, as before). */
    private final Places places;

    // settings
    private boolean liftOn, gripperOn;
    private int liftMaxHeight, liftBaseItems, liftItemsPerLevel, liftMaxPerPlayer;
    private long liftTripTicks, liftTicksPerBlock;
    private boolean liftParticles;
    private int gripperRadius, gripperRadiusPerLevel, gripperMaxRadius, gripperMaxPerPlayer, gripperPlayerDistance;
    private double gripperStrength, gripperStrengthPerLevel, gripperMaxUp;
    private boolean gripperAnimals;

    // counters (debug dump, status)
    volatile long liftTrips, liftItems, liftReturned, gripperPulls, gripperNanos, gripperPasses;

    LiftGripper(BlockIntegrations plugin, ComboManager combos, TaskGroup tasks) {
        this.plugin = plugin;
        this.combos = combos;
        this.tasks = tasks;
        this.places = new Places(tasks);
    }

    void start() {
        loadSettings();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        tasks.timer(41L, 5L, this::liftPass);
        tasks.timer(43L, 1L, this::gripperTick);
    }

    void reload() {
        loadSettings();
    }

    /** Server stop: everything on its way goes back into its barrel. */
    void shutdown() {
        for (Map.Entry<BlockKey, LiftState> entry : lifts.entrySet()) {
            try { returnAll(entry.getKey(), entry.getValue(), true); }
            catch (RuntimeException notThisThread) { /* Folia: the barrel's region is no longer reachable while stopping */ }
        }
        lifts.clear();
    }

    private void loadSettings() {
        FileConfiguration config = plugin.getConfig();
        liftOn = BlockIntegrations.enabled(plugin, Feature.ITEM_LIFT);
        gripperOn = BlockIntegrations.enabled(plugin, Feature.MOB_GRIPPER);
        liftMaxHeight = Math.max(1, Math.min(256, config.getInt("item-lift.max-height", 64)));
        liftBaseItems = Math.max(1, Math.min(64, config.getInt("item-lift.items-per-trip", 8)));
        liftItemsPerLevel = Math.max(0, Math.min(64, config.getInt("item-lift.items-per-level", 8)));
        liftTripTicks = Math.max(1L, Math.min(1200L, config.getLong("item-lift.trip-ticks", 20L)));
        liftTicksPerBlock = Math.max(0L, Math.min(100L, config.getLong("item-lift.ticks-per-block", 2L)));
        liftMaxPerPlayer = Math.max(0, Math.min(1000, config.getInt("item-lift.max-per-player", 10)));
        liftParticles = config.getBoolean("item-lift.play-particles", true);
        gripperRadius = Math.max(1, Math.min(64, config.getInt("mob-gripper.radius", 12)));
        gripperRadiusPerLevel = Math.max(0, Math.min(16, config.getInt("mob-gripper.radius-per-level", 2)));
        gripperMaxRadius = Math.max(gripperRadius, Math.min(64, config.getInt("mob-gripper.max-radius", 24)));
        gripperStrength = bounded(config.getDouble("mob-gripper.strength", 0.2D), 0.01D, 2.0D);
        gripperStrengthPerLevel = bounded(config.getDouble("mob-gripper.strength-per-level", 0.02D), 0.0D, 1.0D);
        gripperMaxUp = bounded(config.getDouble("mob-gripper.max-upward", 0.1D), 0.0D, 1.0D);
        gripperAnimals = config.getBoolean("mob-gripper.pull-animals", false);
        gripperMaxPerPlayer = Math.max(0, Math.min(100, config.getInt("mob-gripper.max-per-player", 2)));
        gripperPlayerDistance = Math.max(0, Math.min(512, config.getInt("mob-gripper.player-distance", 64)));
        FloatLauncherStructure.chainVariant = config.getBoolean("float-launcher.chain-variant", true);
    }

    private static double bounded(double value, double min, double max) {
        return Double.isNaN(value) ? min : Math.max(min, Math.min(max, value));
    }

    boolean featureOn(ComboType type) {
        return type == ComboType.ITEM_LIFT ? liftOn : type != ComboType.MOB_GRIPPER || gripperOn;
    }

    int limit(ComboType type) {
        return type == ComboType.ITEM_LIFT ? liftMaxPerPlayer : type == ComboType.MOB_GRIPPER ? gripperMaxPerPlayer : 0;
    }

    boolean limitReached(Player player, ComboType type) {
        int max = limit(type);
        return FuelMachines.overLimit(max, player.hasPermission(BlockIntegrations.ADMIN_PERMISSION),
                max <= 0 ? 0 : combos.countOwned(player.getUniqueId(), type));
    }

    int levelCap(ComboType type, ComboUpgrade upgrade, int max) {
        if (type == ComboType.MOB_GRIPPER && upgrade == ComboUpgrade.RANGE)
            return Math.min(max, gripperRadiusPerLevel <= 0 ? 0 : (gripperMaxRadius - gripperRadius + gripperRadiusPerLevel - 1) / gripperRadiusPerLevel);
        if (type == ComboType.ITEM_LIFT && upgrade == ComboUpgrade.POWER)
            return Math.min(max, liftItemsPerLevel <= 0 ? 0 : (64 - liftBaseItems + liftItemsPerLevel - 1) / liftItemsPerLevel);
        return max;
    }

    String upgradeValue(String language, ComboType type, ComboUpgrade upgrade, int level) {
        Lang lang = plugin.lang();
        if (type == ComboType.ITEM_LIFT && upgrade == ComboUpgrade.POWER) return lang.plain(language, "combo.value.items-trip", "items", itemsPerTrip(level));
        if (type == ComboType.ITEM_LIFT && upgrade == ComboUpgrade.COOLDOWN)
            return lang.plain(language, "combo.value.lift-speed", "seconds", plugin.number(language, "%.2f", tripTicks(level) / 20.0D),
                    "block", plugin.number(language, "%.2f", ticksPerBlock(level) / 20.0D));
        if (type == ComboType.MOB_GRIPPER && upgrade == ComboUpgrade.RANGE) return lang.plain(language, "combo.value.blocks", "blocks", gripperRadius(level));
        if (type == ComboType.MOB_GRIPPER && upgrade == ComboUpgrade.POWER)
            return lang.plain(language, "combo.value.pull", "value", plugin.number(language, "%.2f", gripperStrength(level)));
        return "-";
    }

    int itemsPerTrip(int level) {
        return Math.min(64, liftBaseItems + Math.max(0, level) * liftItemsPerLevel);
    }

    long tripTicks(int level) {
        return combos.cooldownFor(ComboType.ITEM_LIFT, level, liftTripTicks);
    }

    long ticksPerBlock(int level) {
        return liftTicksPerBlock <= 0 ? 0 : combos.cooldownFor(ComboType.ITEM_LIFT, level, liftTicksPerBlock);
    }

    int gripperRadius(int level) {
        return Math.min(gripperMaxRadius, gripperRadius + Math.max(0, level) * gripperRadiusPerLevel);
    }

    double gripperStrength(int level) {
        return gripperStrength + Math.max(0, level) * gripperStrengthPerLevel;
    }

    // ---------------------------------------------------------------------------------------------
    // chain lift

    /** Chains above the lowest one, counted from the control block upward (1 = only the control chain). */
    static int columnHeight(Block lowest, int max) {
        int height = 0;
        Block at = lowest;
        while (height < max && Chains.is(at.getType())) {
            height++;
            at = at.getRelative(0, 1, 0);
        }
        return height;
    }

    /** Free room for items like {@code sample} in an inventory: empty slots count as full stacks. */
    static int room(ItemStack[] storage, ItemStack sample) {
        int max = Math.max(1, sample.getMaxStackSize());
        int room = 0;
        for (ItemStack slot : storage) {
            if (HarvesterStorage.empty(slot)) room += max;
            else if (slot.isSimilar(sample)) room += Math.max(0, max - slot.getAmount());
        }
        return room;
    }

    /** Ticks a trip takes up a column. */
    static long travelTicks(int height, long ticksPerBlock) {
        return Math.max(1L, height * Math.max(0L, ticksPerBlock));
    }

    private Inventory container(Block block) {
        return plugin.core().compat().platform().getState(block, false) instanceof org.bukkit.block.Container container ? container.getInventory() : null;
    }

    /** May the lift of this owner use a container here: same city, no protected area the lift does not stand in, city rights. */
    private boolean mayUse(Combo lift, Block lowest, Block target) {
        MachineReach reach = new MachineReach(plugin.core().area().regions(), lowest.getLocation());
        var here = reach.at(target.getLocation());
        if (!MachineReach.city(here).equals(reach.city()) || reach.shut(here)) return false;
        return lift.owner() == null || ChestAccess.cityAllows(lift.owner(), target.getLocation());
    }

    private void liftPass() {
        clock += 5;
        for (Combo combo : combos.newCombos()) {
            if (combo.type != ComboType.ITEM_LIFT) continue;
            BlockKey key = combo.key;
            LiftState state = lifts.computeIfAbsent(key, k -> new LiftState());
            places.due(key, key, () -> liftTrip(combo, state));
        }
        lifts.keySet().removeIf(key -> {
            LiftState state = lifts.get(key);
            return combos.combo(key) == null && (state == null || state.transit.isEmpty());
        });
    }

    /** One lift, on the thread of its chunk. */
    private void liftTrip(Combo combo, LiftState state) {
        BlockKey key = combo.key;
        {
            Block lowest = combos.loadedBlock(key);
            if (lowest == null) return;
            if (!ComboType.ITEM_LIFT.isControl(lowest.getType())) {
                combos.valid(key); // gone: removed and spilled
                return;
            }
            Block base = lowest.getRelative(0, -1, 0);
            int height = columnHeight(lowest, liftMaxHeight);
            boolean complete = liftOn && base.getType() == Material.BARREL && flags(plugin).allowed(Key.ITEM_LIFT, lowest.getLocation());
            // a chain was taken out (or added): what travels on the old column comes back
            if (!state.transit.isEmpty() && (height != state.height || !complete)) returnAll(key, state, false);
            state.height = height;
            if (!complete) { state.status = liftOn ? "incomplete" : "off"; return; }
            Block topBlock = lowest.getRelative(0, height, 0);
            Inventory top = container(topBlock);
            Inventory bottom = container(base);
            if (top == null || bottom == null || height >= liftMaxHeight && Chains.is(topBlock.getType())) { state.status = "no-target"; return; }
            if (!mayUse(combo, lowest, topBlock) || !mayUse(combo, lowest, base)) { state.status = "denied"; return; }
            long now = lowest.getWorld().getGameTime();
            // arrivals
            for (var it = state.transit.iterator(); it.hasNext(); ) {
                Packet packet = it.next();
                if (now < packet.arrival) continue;
                it.remove();
                Map<Integer, ItemStack> rest = top.addItem(packet.items.clone());
                int stayed = 0;
                for (ItemStack left : rest.values()) stayed += left.getAmount();
                liftItems += packet.items.getAmount() - stayed;
                state.delivered += packet.items.getAmount() - stayed;
                for (ItemStack left : rest.values()) giveBack(base, bottom, left);
            }
            // departure
            if (now >= state.nextTrip) {
                int perTrip = itemsPerTrip(combos.effectiveLevel(combo, ComboUpgrade.POWER));
                state.status = "waiting";
                ItemStack[] contents = bottom.getContents();
                for (int slot = 0; slot < contents.length; slot++) {
                    ItemStack item = contents[slot];
                    if (HarvesterStorage.empty(item)) continue;
                    int inFlight = 0;
                    for (Packet packet : state.transit) if (packet.items.isSimilar(item)) inFlight += packet.items.getAmount();
                    int amount = Math.min(perTrip, Math.min(item.getAmount(), room(top.getStorageContents(), item) - inFlight));
                    if (amount <= 0) { state.status = "full"; continue; }
                    ItemStack moving = item.clone();
                    moving.setAmount(amount);
                    if (item.getAmount() <= amount) bottom.setItem(slot, null);
                    else { item.setAmount(item.getAmount() - amount); bottom.setItem(slot, item); }
                    int level = combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN);
                    state.transit.add(new Packet(moving, now + travelTicks(height, ticksPerBlock(level)), height));
                    state.nextTrip = now + tripTicks(level);
                    state.status = "running";
                    liftTrips++;
                    break;
                }
            }
            if (liftParticles && !state.transit.isEmpty()) {
                long perBlock = ticksPerBlock(combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
                for (Packet packet : state.transit) {
                    double progress = 1.0D - Math.min(1.0D, Math.max(0.0D, (packet.arrival - now) / (double) travelTicks(packet.height, perBlock)));
                    plugin.core().particle().spawn(Particle.END_ROD, lowest.getLocation().add(0.5D, progress * packet.height, 0.5D), 1, 0.05D, 0.05D, 0.05D, 0.0D, null);
                }
            }
        }
    }

    private void giveBack(Block base, Inventory bottom, ItemStack items) {
        Map<Integer, ItemStack> rest = bottom == null ? Map.of(0, items) : bottom.addItem(items);
        for (ItemStack left : rest.values()) base.getWorld().dropItemNaturally(base.getLocation().add(0.5D, 1.0D, 0.5D), left);
        liftReturned += items.getAmount();
    }

    /** Everything in transit goes back into the barrel, or drops at the barrel when it is full or gone. */
    private void returnAll(BlockKey key, LiftState state, boolean evenUnloaded) {
        if (state.transit.isEmpty()) return;
        World world = Bukkit.getWorld(key.worldId());
        if (world == null) { state.transit.clear(); return; }
        if (!evenUnloaded && !world.isChunkLoaded(key.chunkX(), key.chunkZ())) return;
        Block base = world.getBlockAt(key.x(), key.y() - 1, key.z());
        Inventory bottom = base.getType() == Material.BARREL ? container(base) : null;
        for (Packet packet : state.transit) giveBack(base, bottom, packet.items);
        state.transit.clear();
    }

    /** Before the barrel's chunk unloads, travelling items go back (nothing is lost with the chunk). */
    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        if (lifts.isEmpty()) return;
        UUID world = event.getWorld().getUID();
        int cx = event.getChunk().getX(), cz = event.getChunk().getZ();
        for (Map.Entry<BlockKey, LiftState> entry : lifts.entrySet()) {
            BlockKey key = entry.getKey();
            if (key.worldId().equals(world) && key.chunkX() == cx && key.chunkZ() == cz) returnAll(key, entry.getValue(), false);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // mob gripper

    /** Which mobs a gripper may pull (pure rules for the tests). */
    static boolean pullable(boolean hostile, boolean animal, boolean animalsToo, boolean playerOrNpc, boolean tamed, boolean named,
            boolean boss, boolean riding, boolean leashed) {
        if (playerOrNpc || tamed || named || boss || riding || leashed) return false;
        return hostile || animalsToo && animal;
    }

    /** The push toward the gripper: horizontal toward it at {@code strength}, upward at most {@code maxUp}. */
    static Vector pull(double fromX, double fromY, double fromZ, double toX, double toY, double toZ, double strength, double maxUp) {
        Vector direction = new Vector(toX - fromX, toY - fromY, toZ - fromZ);
        if (direction.lengthSquared() < 1e-6) return new Vector();
        direction.normalize().multiply(strength);
        if (direction.getY() > maxUp) direction.setY(maxUp);
        return direction;
    }

    private void gripperTick() {
        gripClock++;
        if (!gripperOn) return;
        long start = System.nanoTime();
        boolean any = false;
        for (Combo combo : combos.newCombos()) {
            if (combo.type != ComboType.MOB_GRIPPER) continue;
            int slot = Math.floorMod(combo.key.hashCode(), 20);
            // spread over the second: each gripper looks for mobs on its own tick, and pushes them every 5 ticks
            if (slot == clockTick()) { any = true; places.due(new GripJob(combo.key, true), combo.key, () -> grip(combo)); }
            if (slot % 5 == clockTick() % 5) { any = true; places.due(new GripJob(combo.key, false), combo.key, () -> push(combo)); }
        }
        targets.keySet().removeIf(key -> combos.combo(key) == null);
        if (any) { gripperNanos += System.nanoTime() - start; gripperPasses++; }
    }

    private long gripClock;
    /** The mobs a gripper found in its last search, pushed until the next search. */
    private final Map<BlockKey, List<LivingEntity>> targets = new java.util.concurrent.ConcurrentHashMap<>();
    /** A search ({@code grip}) or a push of one gripper, for {@link Places#due}. */
    private record GripJob(BlockKey key, boolean grip) {}

    private int clockTick() {
        return (int) Math.floorMod(gripClock, 20L);
    }

    private void grip(Combo combo) {
        Block control = combos.loadedBlock(combo.key);
        if (control == null || !ComboType.MOB_GRIPPER.matches(control)
                || !flags(plugin).allowed(Key.MOB_GRIPPER, control.getLocation())) { targets.remove(combo.key); return; }
        World world = control.getWorld();
        Location centre = control.getLocation().add(0.5D, 0.5D, 0.5D);
        if (gripperPlayerDistance > 0 && !playerWithin(world, centre, gripperPlayerDistance)) { targets.remove(combo.key); return; }
        int radius = gripperRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
        MachineReach reach = null;
        List<LivingEntity> found = new ArrayList<>();
        for (Entity entity : Places.nearby(Entity.class, centre, radius, radius, radius, e -> e instanceof LivingEntity,
                () -> world.getNearbyEntities(centre, radius, radius, radius, e -> e instanceof LivingEntity))) {
            LivingEntity mob = (LivingEntity) entity;
            Location at = mob.getLocation();
            if (at.distanceSquared(centre) > (double) radius * radius || at.distanceSquared(centre) < 2.25D) continue;
            if (!pullable(MobKinds.hostile(mob.getType()), MobKinds.animal(mob.getType()), gripperAnimals,
                    mob instanceof Player || mob instanceof org.bukkit.entity.AbstractVillager, mob instanceof org.bukkit.entity.Tameable t && t.isTamed(),
                    mob.getCustomName() != null, isBoss(mob), mob.isInsideVehicle(), mob.isLeashed())) continue;
            if (reach == null) reach = new MachineReach(plugin.core().area().regions(), centre);
            if (reach.shut(at)) continue;
            found.add(mob);
        }
        targets.put(combo.key, found);
    }

    private void push(Combo combo) {
        List<LivingEntity> found = targets.get(combo.key);
        if (found == null || found.isEmpty()) return;
        Block control = combos.loadedBlock(combo.key);
        if (control == null || !ComboType.MOB_GRIPPER.matches(control)
                || !flags(plugin).allowed(Key.MOB_GRIPPER, control.getLocation())) { targets.remove(combo.key); return; }
        Location centre = control.getLocation().add(0.5D, 0.5D, 0.5D);
        double strength = gripperStrength(combos.effectiveLevel(combo, ComboUpgrade.POWER));
        for (LivingEntity mob : found) {
            if (!mob.isValid() || !mob.getWorld().equals(centre.getWorld())) continue;
            Location at = mob.getLocation();
            if (at.distanceSquared(centre) < 2.25D) continue;
            Vector push = pull(at.getX(), at.getY(), at.getZ(), centre.getX(), centre.getY(), centre.getZ(), strength, gripperMaxUp);
            mob.setVelocity(mob.getVelocity().add(push));
            gripperPulls++;
        }
    }

    private static boolean isBoss(LivingEntity mob) {
        return mob instanceof org.bukkit.entity.Boss || mob instanceof org.bukkit.entity.ElderGuardian || mob instanceof org.bukkit.entity.Warden;
    }

    private static boolean playerWithin(World world, Location at, int distance) {
        double max = (double) distance * distance;
        for (Player player : world.getPlayers()) if (player.getLocation().distanceSquared(at) <= max) return true;
        return false;
    }

    int gripperRadiusOf(Combo combo) {
        return gripperRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
    }

    // ---------------------------------------------------------------------------------------------
    // ComboManager hooks

    /** The lift or gripper is gone: travelling items go back into the barrel or drop there. */
    void removed(Combo combo) {
        LiftState state = lifts.remove(combo.key);
        if (state != null) returnAll(combo.key, state, false);
    }

    void addMenu(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) {
        Lang lang = plugin.lang();
        if (combo.type == ComboType.ITEM_LIFT) {
            LiftState state = lifts.get(combo.key);
            String status = state == null ? "idle" : state.status;
            body.add(DialogBody.plainMessage(lang.component(player, "item-lift.status." + status, "height", state == null ? 0 : state.height,
                    "moving", state == null ? 0 : state.transit.size(), "delivered", state == null ? 0 : state.delivered)));
            body.add(DialogBody.plainMessage(lang.component(player, "item-lift.note", "max", liftMaxHeight)));
        } else if (combo.type == ComboType.MOB_GRIPPER) {
            body.add(DialogBody.plainMessage(lang.component(player, "mob-gripper.line", "radius", gripperRadiusOf(combo),
                    "distance", gripperPlayerDistance)));
            body.add(DialogBody.plainMessage(lang.component(player, "mob-gripper.note")));
        }
    }

    List<Component> dashboardLines(CommandSender viewer, Combo combo) {
        if (combo.type != ComboType.ITEM_LIFT) return List.of();
        LiftState state = lifts.get(combo.key);
        if (state == null) return List.of();
        return List.of(plugin.lang().component(viewer, "item-lift.status." + state.status, "height", state.height,
                "moving", state.transit.size(), "delivered", state.delivered));
    }

    /** Dashboard: a lift whose top is full shows "output". */
    String dashboardState(Combo combo) {
        LiftState state = lifts.get(combo.key);
        return combo.type == ComboType.ITEM_LIFT && state != null && "full".equals(state.status) ? "output" : null;
    }

    String guideNote(String language, ComboType type) {
        Lang lang = plugin.lang();
        return switch (type) {
            case ITEM_LIFT -> lang.plain(language, "combo.guide.item-lift", "max", liftMaxHeight);
            case MOB_GRIPPER -> lang.plain(language, "combo.guide.mob-gripper", "radius", gripperRadius, "max", gripperMaxRadius);
            default -> null;
        };
    }

    // debug
    LiftState liftState(BlockKey key) { return lifts.get(key); }
    String counters() {
        return "liftTrips=" + liftTrips + " liftItems=" + liftItems + " liftReturned=" + liftReturned + " gripperPulls=" + gripperPulls
                + " gripperPasses=" + gripperPasses + " gripperMillis=" + String.format(java.util.Locale.ROOT, "%.3f", gripperNanos / 1e6);
    }
}
