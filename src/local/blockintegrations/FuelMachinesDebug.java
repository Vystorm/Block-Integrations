package local.blockintegrations;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Test hook for server checks without a game client (2.51.0). Exists only when the server is started with
 * {@code -Dblockintegrations.fuelDebug=true}: then the console command {@code /bifuel} registers machines built with
 * setblock, fills their inventories, sets range, pause, player mode and levels, and dumps tickets, fuel and XP. Without
 * the property nothing is registered and no player can reach any of this.
 */
final class FuelMachinesDebug {
    static final String PROPERTY = "blockintegrations.fuelDebug";

    private FuelMachinesDebug() {
    }

    static void registerIfAsked(BlockIntegrations plugin, FuelMachines machines) {
        if (!Boolean.getBoolean(PROPERTY)) return;
        try {
            CommandMap map = (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            map.register("blockintegrations", new Command("bifuel") {
                @Override public boolean execute(CommandSender sender, String label, String[] args) {
                    if (!(sender instanceof org.bukkit.command.ConsoleCommandSender) && !(sender instanceof org.bukkit.command.RemoteConsoleCommandSender)) {
                        sender.sendMessage("console only");
                        return true;
                    }
                    try {
                        run(plugin, machines, sender, args);
                    } catch (RuntimeException failure) {
                        sender.sendMessage("bifuel failed: " + failure);
                    }
                    return true;
                }
            });
            plugin.getLogger().warning("Fuel machine debug command /bifuel is registered (" + PROPERTY + "); never use this on a live server.");
        } catch (ReflectiveOperationException failure) {
            plugin.getLogger().warning("Cannot register /bifuel: " + failure);
        }
    }

    private static Block block(String[] args) {
        World world = Bukkit.getWorld(args[1]);
        if (world == null) throw new IllegalArgumentException("no world " + args[1]);
        return world.getBlockAt(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
    }

    private static void run(BlockIntegrations plugin, FuelMachines machines, CommandSender out, String[] args) {
        ComboManager combos = plugin.comboManager();
        String sub = args.length == 0 ? "dump" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "make" -> { // make <world> x y z <owner uuid>
                Combo combo = combos.debugRecognize(block(args), UUID.fromString(args[5]));
                out.sendMessage("make " + (combo == null ? "none" : combo.type.configKey + " " + combo.key.serialize()));
            }
            case "fuel", "input" -> { // fuel <world> x y z MATERIAL amount
                BlockKey key = BlockKey.of(block(args));
                HarvesterStorage store = sub.equals("fuel") ? machines.fuelStore() : machines.inputStore();
                Inventory inventory = store.inventory(key);
                Material material = Material.valueOf(args[5].toUpperCase(Locale.ROOT));
                int left = Integer.parseInt(args[6]);
                while (left > 0) {
                    int amount = Math.min(left, material.getMaxStackSize());
                    Map<Integer, ItemStack> rest = inventory.addItem(new ItemStack(material, amount));
                    left -= amount;
                    if (!rest.isEmpty()) { out.sendMessage(sub + ": full, " + (left + rest.values().iterator().next().getAmount()) + " not added"); break; }
                }
                machines.saveNow();
                out.sendMessage(sub + " ok used=" + store.used(key));
            }
            case "range", "pause", "mode" -> { // range <world> x y z side | pause ... on|off | mode ... on|off
                BlockKey key = BlockKey.of(block(args));
                FuelMachines.State state = machines.stateFor(key);
                if (sub.equals("range")) { state.side = Math.max(1, Integer.parseInt(args[5]) | 1); state.wanted = List.of(); }
                if (sub.equals("pause")) state.paused = args[5].equalsIgnoreCase("on");
                if (sub.equals("mode")) state.playerMode = args[5].equalsIgnoreCase("on");
                machines.saveNow();
                out.sendMessage(sub + " ok side=" + state.side + " paused=" + state.paused + " playerMode=" + state.playerMode);
            }
            case "click" -> { // click <world> x y z ITEM: a right-click of a stand-in player (not sneaking) through the plugin manager
                Block block = block(args);
                Material item = Material.valueOf(args[5].toUpperCase(Locale.ROOT));
                org.bukkit.entity.Player probe = standIn(block, null);
                org.bukkit.event.player.PlayerInteractEvent event = new org.bukkit.event.player.PlayerInteractEvent(probe,
                        org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, new ItemStack(item), block, org.bukkit.block.BlockFace.UP,
                        org.bukkit.inventory.EquipmentSlot.HAND);
                Bukkit.getPluginManager().callEvent(event);
                out.sendMessage("click " + item + " on " + block.getType() + ": useInteractedBlock=" + event.useInteractedBlock()
                        + " useItemInHand=" + event.useItemInHand());
            }
            case "bucket" -> { // bucket <world> x y z EMPTY|LAVA|WATER owner|stranger: a player's bucket on a cauldron, through the real event
                Block block = block(args);
                Combo torch = combos.combo(BlockKey.of(block));
                UUID who = args[6].equalsIgnoreCase("owner") && torch != null && torch.owner() != null ? torch.owner()
                        : UUID.nameUUIDFromBytes("bifuel-stranger".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Material to = switch (args[5].toUpperCase(Locale.ROOT)) {
                    case "LAVA" -> Material.LAVA_CAULDRON;
                    case "WATER" -> Material.WATER_CAULDRON;
                    default -> Material.CAULDRON;
                };
                org.bukkit.block.BlockState next = block.getState();
                next.setType(to);
                org.bukkit.event.block.CauldronLevelChangeEvent event = new org.bukkit.event.block.CauldronLevelChangeEvent(block, standIn(block, who),
                        to == Material.CAULDRON ? org.bukkit.event.block.CauldronLevelChangeEvent.ChangeReason.BUCKET_FILL
                                : org.bukkit.event.block.CauldronLevelChangeEvent.ChangeReason.BUCKET_EMPTY, next);
                Bukkit.getPluginManager().callEvent(event);
                if (!event.isCancelled()) event.getNewState().update(true);
                out.sendMessage("bucket " + to + " by " + args[6] + ": cancelled=" + event.isCancelled() + " now=" + block.getType());
            }
            case "break" -> { // break <world> x y z: a stand-in player breaks the block through the real event
                Block block = block(args);
                org.bukkit.event.block.BlockBreakEvent event = new org.bukkit.event.block.BlockBreakEvent(block, standIn(block, null));
                Bukkit.getPluginManager().callEvent(event);
                if (!event.isCancelled()) block.setType(Material.AIR);
                out.sendMessage("break cancelled=" + event.isCancelled() + " now=" + block.getType());
            }
            case "grenade" -> { // grenade <world> x y z TYPE: a dispenser at x y z (facing up) gets one grenade; a redstone block beside fires it
                Block block = block(args);
                GrenadeType type = GrenadeType.valueOf(args[5].toUpperCase(Locale.ROOT));
                block.setBlockData(Bukkit.createBlockData("minecraft:dispenser[facing=up]"));
                if (block.getState() instanceof org.bukkit.block.Dispenser dispenser) dispenser.getInventory().setItem(0, plugin.grenades().item(type, 1));
                block.getRelative(1, 0, 0).setType(Material.REDSTONE_BLOCK);
                out.sendMessage("grenade " + type + " loaded and fired from " + block.getX() + " " + block.getY() + " " + block.getZ());
            }
            case "lift" -> { // lift <world> x y z: state of a chain lift
                LiftGripper.LiftState st = combos.liftGripper().liftState(BlockKey.of(block(args)));
                out.sendMessage("lift " + (st == null ? "none" : "status=" + st.status + " height=" + st.height + " moving=" + st.transit.size() + " delivered=" + st.delivered)
                        + " " + combos.liftGripper().counters());
            }
            case "mapcolor" -> { // mapcolor MATERIAL...: the server's map colour of each block (RGB)
                StringBuilder line = new StringBuilder("mapcolor");
                for (int i = 1; i < args.length; i++) {
                    Material m = Material.matchMaterial(args[i]);
                    Object rgb = "?";
                    try {
                        Object data = m.createBlockData();
                        Object colour = data.getClass().getMethod("getMapColor").invoke(data);
                        rgb = Integer.toHexString((int) colour.getClass().getMethod("asRGB").invoke(colour));
                    } catch (ReflectiveOperationException | RuntimeException none) {
                        rgb = "n/a";
                    }
                    line.append(' ').append(args[i]).append('=').append(rgb);
                }
                out.sendMessage(line.toString());
            }
            case "deposit" -> { // deposit <world> x y z points: as the menu's "put XP in" (capacity applies), without a player
                BlockKey key = BlockKey.of(block(args));
                Combo combo = combos.combo(key);
                int capacity = machines.loaderCapacity(combo == null ? 0 : combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
                int taken = machines.stateFor(key).tank.deposit(Integer.parseInt(args[5]), capacity);
                machines.saveNow();
                out.sendMessage("deposit taken=" + taken + " capacity=" + capacity + " stored=" + machines.stateFor(key).tank.left);
            }
            case "drain" -> { // drain <world> x y z: empties the fuel slots and the burning rest
                BlockKey key = BlockKey.of(block(args));
                machines.fuelStore().takeAll(key);
                machines.stateFor(key).tank.left = 0;
                out.sendMessage("drain ok");
            }
            case "level" -> { // level <world> x y z UPGRADE n
                Combo combo = combos.combo(BlockKey.of(block(args)));
                ComboUpgrade upgrade = ComboUpgrade.valueOf(args[5].toUpperCase(Locale.ROOT));
                int wanted = Integer.parseInt(args[6]);
                while (combo != null && combo.level(upgrade) < wanted && combo.upgrade(upgrade)) { }
                combos.debugSave();
                out.sendMessage("level " + (combo == null ? "none" : upgrade + "=" + combo.level(upgrade)));
            }
            case "xp" -> { // xp <world> x y z
                BlockKey key = BlockKey.of(block(args));
                FuelMachines.State state = machines.stateOf(key);
                out.sendMessage("xp " + (state == null ? "none" : String.format(Locale.ROOT, "%.4f status=%s", state.xp, state.status))
                        + " input=" + count(machines.inputStore().contents(key)));
            }
            case "spawncheck" -> { // spawncheck <world> x y z ENTITY REASON
                Block block = block(args);
                boolean blocked = machines.blocksSpawn(block.getLocation().add(0.5, 0, 0.5), args[6].toUpperCase(Locale.ROOT),
                        org.bukkit.entity.EntityType.valueOf(args[5].toUpperCase(Locale.ROOT)));
                out.sendMessage("spawncheck " + args[5] + " " + args[6] + " blocked=" + blocked);
            }
            case "spawn" -> { // spawn <world> x y z ENTITY REASON: a real spawn through the server with that reason
                Block block = block(args);
                org.bukkit.entity.EntityType type = org.bukkit.entity.EntityType.valueOf(args[5].toUpperCase(Locale.ROOT));
                try {
                    Class<?> reasons = Class.forName("org.bukkit.event.entity.CreatureSpawnEvent$SpawnReason");
                    Object reason = reasons.getField(args[6].toUpperCase(Locale.ROOT)).get(null);
                    java.lang.reflect.Method spawn = World.class.getMethod("spawn", org.bukkit.Location.class, Class.class, reasons, java.util.function.Consumer.class);
                    java.util.function.Consumer<org.bukkit.entity.Entity> none = entity -> { };
                    org.bukkit.entity.Entity entity = (org.bukkit.entity.Entity) spawn.invoke(block.getWorld(), block.getLocation().add(0.5, 0, 0.5),
                            type.getEntityClass(), reason, none);
                    out.sendMessage("spawn " + type + " " + args[6] + " valid=" + (entity != null && entity.isValid()));
                } catch (ReflectiveOperationException failure) {
                    out.sendMessage("spawn: no reason-aware spawn on this server (" + failure + ")");
                }
            }
            case "mobs" -> { // mobs <world> x1 z1 x2 z2: hostile mobs in the box, inside and outside mega torches
                World world = Bukkit.getWorld(args[1]);
                int x1 = Integer.parseInt(args[2]), z1 = Integer.parseInt(args[3]), x2 = Integer.parseInt(args[4]), z2 = Integer.parseInt(args[5]);
                org.bukkit.util.BoundingBox box = new org.bukkit.util.BoundingBox(Math.min(x1, x2), world.getMinHeight(), Math.min(z1, z2),
                        Math.max(x1, x2) + 1, world.getMaxHeight(), Math.max(z1, z2) + 1);
                int inside = 0, outside = 0, tagged = 0, kept = 0;
                java.util.Map<String, Integer> types = new java.util.TreeMap<>();
                NamespacedKeyHolder.init(plugin.host());
                for (org.bukkit.entity.Entity entity : world.getNearbyEntities(box, e -> MobKinds.hostile(e.getType()))) {
                    org.bukkit.Location at = entity.getLocation();
                    if (machines.torches().covering(world.getUID(), at.getX(), at.getY(), at.getZ()) != null) inside++; else outside++;
                    if (entity.getPersistentDataContainer().has(NamespacedKeyHolder.key, org.bukkit.persistence.PersistentDataType.STRING)) tagged++;
                    if (entity instanceof org.bukkit.entity.LivingEntity living && !living.getRemoveWhenFarAway()) kept++;
                    types.merge(entity.getType().name().toLowerCase(Locale.ROOT), 1, Integer::sum);
                }
                out.sendMessage("mobs inTorch=" + inside + " outside=" + outside + " fromLoader=" + tagged + " noDespawn=" + kept + " " + types);
            }
            default -> dump(plugin, machines, out);
        }
    }

    /** A stand-in player next to a block: answers location, world, id and name; every other call gets a neutral default. */
    private static org.bukkit.entity.Player standIn(Block near, UUID given) {
        UUID id = given != null ? given : UUID.nameUUIDFromBytes("bifuel-probe".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.bukkit.Location at = near.getLocation().add(0.5, 1, 2.5);
        return (org.bukkit.entity.Player) java.lang.reflect.Proxy.newProxyInstance(FuelMachinesDebug.class.getClassLoader(),
                new Class<?>[] {org.bukkit.entity.Player.class}, (proxy, method, a) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getName", "getDisplayName" -> "FuelProbe";
                    case "getLocation", "getEyeLocation" -> at.clone();
                    case "getWorld" -> near.getWorld();
                    case "isOnline", "isValid" -> true;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == a[0];
                    case "toString" -> "FuelProbe";
                    default -> {
                        Class<?> type = method.getReturnType();
                        if (type == boolean.class) yield false;
                        if (type == int.class) yield 0;
                        if (type == long.class) yield 0L;
                        if (type == double.class) yield 0d;
                        if (type == float.class) yield 0f;
                        if (type == short.class) yield (short) 0;
                        if (type == byte.class) yield (byte) 0;
                        if (type == char.class) yield (char) 0;
                        yield null;
                    }
                });
    }

    /** The PDC key FuelMachines marks loader mobs with. */
    private static final class NamespacedKeyHolder {
        static org.bukkit.NamespacedKey key;

        static void init(Plugin plugin) {
            if (key == null) key = new org.bukkit.NamespacedKey("blockintegrations", "loader-mob");
        }
    }

    private static String count(ItemStack[] contents) {
        StringBuilder text = new StringBuilder();
        java.util.Map<Material, Integer> counts = new java.util.TreeMap<>();
        for (ItemStack item : contents) if (!HarvesterStorage.empty(item)) counts.merge(item.getType(), item.getAmount(), Integer::sum);
        counts.forEach((type, amount) -> text.append(type.name().toLowerCase(Locale.ROOT)).append('x').append(amount).append(' '));
        return text.length() == 0 ? "-" : text.toString().trim();
    }

    private static void dump(BlockIntegrations plugin, FuelMachines machines, CommandSender out) {
        ChunkTickets tickets = machines.tickets();
        out.sendMessage("tickets held=" + tickets.heldChunks() + " placed=" + tickets.placedTickets() + " pending=" + tickets.pendingTickets()
                + " cap=" + tickets.cap() + " torches=" + machines.torches().size() + " " + machines.counters());
        for (World world : Bukkit.getWorlds()) {
            Collection<Chunk> ours = world.getPluginChunkTickets().getOrDefault(plugin.host(), List.of());
            if (ours.isEmpty()) continue;
            StringBuilder list = new StringBuilder();
            for (Chunk chunk : ours) list.append(chunk.getX()).append(',').append(chunk.getZ()).append(' ');
            out.sendMessage("api " + world.getName() + " tickets=" + ours.size() + " [" + list.toString().trim() + "]");
        }
        for (Combo combo : plugin.comboManager().fuelCombos()) {
            FuelMachines.State state = machines.stateOf(combo.key);
            out.sendMessage(combo.type.configKey + " " + combo.key.serialize() + " owner=" + combo.owner()
                    + (state == null ? " (no state)" : String.format(Locale.ROOT, " status=%s side=%d paused=%s mode=%s left=%.4f burning=%s xp=%.4f torch=%s",
                    state.status, state.side, state.paused, state.playerMode, state.tank.left, state.tank.burning, state.xp, state.torchActive))
                    + " held=" + tickets.chunks(combo.key).size() + " fuel=" + count(machines.fuelStore().contents(combo.key)));
        }
    }
}
