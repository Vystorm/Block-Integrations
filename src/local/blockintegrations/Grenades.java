package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.region.Region;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

/**
 * Throwable grenades (2.50.0): fill, dig, growth, seed and light grenades. A grenade is a snowball marked in its
 * persistent data; it is thrown and dispensed exactly like a snowball (vanilla projectile, arc and sound) and acts
 * where it lands. Impacts are queued and at most {@code grenades.max-per-tick} run per tick; each one reads only the
 * few columns around it. The planning is pure ({@link FillPlan}, {@link DigPlan}, {@link GrowPlan},
 * {@link LightPlan}); this class reads the world for them and applies the result.
 */
final class Grenades implements Listener {
    static final String USE = "blockintegrations.grenade.use";
    static final String CRAFT = "blockintegrations.grenade.craft";
    static final int MAX_FALL = 32;
    private static final int QUEUE_LIMIT = 512;

    /** One landed grenade, kept until its tick. {@code actor} is null for a dispenser. */
    record Impact(GrenadeType type, World world, int x, int y, int z, Player actor) {}

    private final BlockIntegrations plugin;
    private final NamespacedKey key;
    private final TaskGroup tasks;
    private final Map<GrenadeType, NamespacedKey> recipes = new EnumMap<>(GrenadeType.class);
    /** Landed grenades; written by the landing grenade's region, taken by the one-tick pass. */
    private final java.util.concurrent.ConcurrentLinkedQueue<Impact> queue = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Map<java.util.UUID, Long> lastRefusal = new java.util.concurrent.ConcurrentHashMap<>();
    /** Folia: each impact runs on the thread of the chunk it landed in (inline on Paper, as before). */
    private final Places places;
    private int maxPerTick = 4;
    private boolean packModels = true;
    private boolean packRegistered;
    private Set<Material> digMaterials = Set.of();

    Grenades(BlockIntegrations plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin.host(), "grenade");
        this.tasks = plugin.core().tasks().of(plugin.host(), "BlockIntegrations/Grenades");
        this.places = new Places(tasks);
    }

    // ------------------------------------------------------------------ life cycle

    void start() {
        packModels = plugin.getConfig().getBoolean("grenades.pack-models", true); // read once, like the pack
        reloadSettings();
        registerRecipes();
        Bukkit.getPluginManager().registerEvents(this, plugin.host());
        handleSharedEvents(plugin.core().priority().stages());
        tasks.timer(1L, 1L, this::tick);
        if (packModels) registerPack();
        tasks.eachPlayer(this::discover);
    }

    void reloadSettings() {
        maxPerTick = Math.clamp(plugin.getConfig().getInt("grenades.max-per-tick", 4), 1, 64);
        digMaterials = digMaterials(plugin.getConfig());
    }

    void shutdown() {
        tasks.close();
        queue.clear();
        HandlerList.unregisterAll(this);
        for (NamespacedKey recipe : recipes.values()) {
            try { Bukkit.removeRecipe(recipe); } catch (RuntimeException ignored) { /* server stopping */ }
        }
        recipes.clear();
    }

    /** The item models go into Core's resource pack; without Core's pack (or on old clients) a grenade is a snowball. */
    private void registerPack() {
        try {
            plugin.core().ressource().packs().register(plugin.host(), GrenadeModels.MODULE, List.of(GrenadeModels.NAMESPACE), GrenadeModels.files(), 0);
            packRegistered = true;
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().info("Grenade item models not added to the resource pack (" + failure + "); grenades look like snowballs.");
        }
    }

    boolean packRegistered() { return packRegistered; }

    // ------------------------------------------------------------------ settings

    private ConfigurationSection section(GrenadeType.Kind kind) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("grenades." + kind.section());
        return section != null ? section : new org.bukkit.configuration.MemoryConfiguration();
    }

    private int number(GrenadeType.Kind kind, String path, int fallback, int min, int max) {
        return Math.clamp(section(kind).getInt(path, fallback), min, max);
    }

    int craftYield(GrenadeType type) { return number(type.kind, "yield", 1, 1, 16); }

    boolean on(GrenadeType type) { return BlockIntegrations.enabled(plugin, type.kind.feature()); }

    static final List<String> DIG_DEFAULTS = List.of("DIRT", "GRASS_BLOCK", "COARSE_DIRT", "ROOTED_DIRT", "PODZOL", "MYCELIUM",
            "DIRT_PATH", "MUD", "CLAY", "MOSS_BLOCK", "SAND", "RED_SAND", "GRAVEL",
            "SANDSTONE", "RED_SANDSTONE", "STONE", "GRANITE", "DIORITE", "ANDESITE", "TUFF", "CALCITE", "DRIPSTONE_BLOCK",
            "DEEPSLATE", "NETHERRACK", "SOUL_SAND", "SOUL_SOIL", "END_STONE", "SNOW_BLOCK", "POWDER_SNOW", "TERRACOTTA",
            "WHITE_TERRACOTTA", "ORANGE_TERRACOTTA", "YELLOW_TERRACOTTA", "BROWN_TERRACOTTA", "RED_TERRACOTTA",
            "LIGHT_GRAY_TERRACOTTA");

    /** The configured natural blocks (unknown names skipped quietly: newer blocks on older servers), ores when switched on. */
    static Set<Material> digMaterials(ConfigurationSection config) {
        List<String> names = config.isList("grenades.dig.materials") ? config.getStringList("grenades.dig.materials") : DIG_DEFAULTS;
        Set<Material> set = EnumSet.noneOf(Material.class);
        for (String name : names) {
            Material material = Material.matchMaterial(name.trim());
            if (material != null && material.isBlock()) set.add(material);
        }
        boolean ores = config.getBoolean("grenades.dig.ores", false);
        for (Material material : Material.values()) {
            if (!material.name().endsWith("_ORE")) continue;
            if (ores && material.isBlock()) set.add(material); else set.remove(material);
        }
        set.removeAll(List.of(Material.BEDROCK, Material.WATER, Material.LAVA, Material.AIR));
        return set;
    }

    // ------------------------------------------------------------------ items and recipes

    /** The grenade type of an item, or null. */
    GrenadeType of(ItemStack item) {
        if (item == null || item.getType() != Material.SNOWBALL || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return GrenadeType.byId(id);
    }

    /** A stack of grenades, named in the server language so stacks from every crafter merge. */
    ItemStack item(GrenadeType type, int amount) {
        ItemStack item = new ItemStack(Material.SNOWBALL, Math.clamp(amount, 1, 16));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type.id());
        if (packModels) GrenadeLook.apply(meta, GrenadeModels.modelString(type));
        item.setItemMeta(meta);
        CommandSender server = Bukkit.getConsoleSender();
        item = plugin.lang().name(item, server, type.nameKey());
        return plugin.lang().lore(item, server, type.loreKey(), "blocks", budget(type), "radius", radius(type));
    }

    private int budget(GrenadeType type) {
        return switch (type.kind) {
            case FILL, DIG -> number(type.kind, "blocks", 32, 1, 256);
            case GROWTH -> number(type.kind, "applications", 24, 1, 256);
            case SEED -> number(type.kind, "plants", 16, 1, 256);
            case LIGHT -> number(type.kind, "torches", 8, 1, 64);
        };
    }

    private int radius(GrenadeType type) {
        return switch (type.kind) {
            case FILL, DIG -> number(type.kind, "radius", 4, 1, 8);
            case GROWTH, SEED -> number(type.kind, "radius", 5, 1, 8);
            case LIGHT -> number(type.kind, "radius", 8, 1, 16);
        };
    }

    private void registerRecipes() {
        for (GrenadeType type : GrenadeType.values()) {
            NamespacedKey recipeKey = new NamespacedKey(plugin.host(), "grenade_" + type.id());
            try {
                ShapedRecipe recipe = new ShapedRecipe(recipeKey, item(type, craftYield(type)));
                recipe.shape("###", "#T#", "###");
                recipe.setIngredient('#', type.ingredient);
                recipe.setIngredient('T', Material.TNT);
                Bukkit.removeRecipe(recipeKey);
                if (Bukkit.addRecipe(recipe)) recipes.put(type, recipeKey);
            } catch (RuntimeException failure) {
                plugin.getLogger().warning("Grenade recipe " + type.id() + " not registered: " + failure);
            }
        }
    }

    private void discover(Player player) {
        if (!player.hasPermission(CRAFT) || recipes.isEmpty()) return;
        try { player.discoverRecipes(recipes.values()); } catch (RuntimeException ignored) { /* recipe book unavailable */ }
    }

    Collection<NamespacedKey> recipeKeys() { return recipes.values(); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) { discover(event.getPlayer()); }

    /** Our recipes get the configured yield and need the switch and the craft permission; grenades are no snowballs in other recipes. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepare(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        GrenadeType ours = null;
        if (recipe instanceof org.bukkit.Keyed keyed) for (var entry : recipes.entrySet()) if (entry.getValue().equals(keyed.getKey())) ours = entry.getKey();
        if (ours == null) {
            for (ItemStack ingredient : event.getInventory().getMatrix())
                if (of(ingredient) != null) { event.getInventory().setResult(null); return; }
            return;
        }
        boolean allowed = on(ours);
        for (HumanEntity viewer : event.getInventory().getViewers()) if (!viewer.hasPermission(CRAFT)) allowed = false;
        event.getInventory().setResult(allowed ? item(ours, craftYield(ours)) : null);
    }

    // ------------------------------------------------------------------ throwing and landing

    void handleSharedEvents(EventStages stages) {
        // a rule of this plugin: no throw while the kind is off or without the permission; the air click comes cancelled
        stages.handle(plugin.host(), PlayerInteractEvent.class, EventStage.ADJUST, true, this::interact);
        stages.handle(plugin.host(), EntityDamageByEntityEvent.class, EventStage.ADJUST, this::damage);
    }

    /* Stage ADJUST (receives cancelled events), registered in handleSharedEvents */
    public void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        GrenadeType type = of(event.getItem());
        if (type == null) return;
        Player player = event.getPlayer();
        boolean off = !on(type), denied = !player.hasPermission(USE);
        if (!off && !denied) {
            if (!flags(plugin).tell(Key.GRENADES, player, player.getLocation())) event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
        long now = System.currentTimeMillis();
        Long last = lastRefusal.put(player.getUniqueId(), now);
        if (last == null || now - last > 2000L) {
            if (off) plugin.off(player, type.kind.feature());
            else plugin.lang().send(player, "grenade.no-permission");
        }
    }

    /* Stage ADJUST: a grenade hurts and pushes nobody */
    public void damage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Snowball snowball && of(snowball.getItem()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        GrenadeType type = of(event.getItem());
        if (type != null && (!on(type) || !flags(plugin).allowed(Key.GRENADES, event.getBlock().getLocation()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball snowball)) return;
        GrenadeType type = of(snowball.getItem());
        if (type == null || !on(type) || queue.size() >= QUEUE_LIMIT) return;
        Block start = event.getHitBlock() != null && event.getHitBlockFace() != null
                ? event.getHitBlock().getRelative(event.getHitBlockFace()) : snowball.getLocation().getBlock();
        Player actor = snowball.getShooter() instanceof Player player ? player : null;
        queue.add(new Impact(type, start.getWorld(), start.getX(), start.getY(), start.getZ(), actor));
    }

    /** Test and probe entry: queue an impact as if a grenade landed in this cell. */
    void impact(Impact impact) { if (queue.size() < QUEUE_LIMIT) queue.add(impact); }

    private void tick() {
        for (int n = 0; n < maxPerTick && !queue.isEmpty(); n++) {
            Impact impact = queue.poll();
            if (impact == null) break;
            if (!on(impact.type()) || !loaded(impact.world(), impact.x(), impact.z())) continue;
            places.at(new Location(impact.world(), impact.x(), impact.y(), impact.z()), () -> land(impact));
        }
    }

    /** One impact, on the thread of the chunk it landed in. */
    private void land(Impact impact) {
        try {
            if (!loaded(impact.world(), impact.x(), impact.z())) return;
            switch (impact.type().kind) {
                case FILL -> fill(impact);
                case DIG -> dig(impact);
                case GROWTH -> grow(impact);
                case SEED -> seed(impact);
                case LIGHT -> light(impact);
            }
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("Grenade " + impact.type().id() + " at " + impact.x() + " " + impact.y() + " " + impact.z() + " failed: " + failure);
        }
    }

    // ------------------------------------------------------------------ world access shared by the kinds

    private static boolean loaded(World world, int x, int z) { return Places.readable(world, x >> 4, z >> 4); }

    private static boolean inHeight(World world, int y) { return y >= world.getMinHeight() && y < world.getMaxHeight(); }

    /**
     * Air, water, a block of the vanilla tag {@code minecraft:replaceable} (grass, ferns, snow, vines, fire ...) or a
     * small flower; never lava. The tag works the same on Spigot, which has no {@code Block#isReplaceable}.
     */
    static boolean open(Block block) {
        Material type = block.getType();
        if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.WATER) return true;
        if (type == Material.LAVA || type == Material.VOID_AIR) return false;
        return Tag.REPLACEABLE.isTagged(type) || Tag.SMALL_FLOWERS.isTagged(type);
    }

    private boolean openAt(World world, int x, int y, int z) {
        return inHeight(world, y) && loaded(world, x, z) && open(world.getBlockAt(x, y, z));
    }

    /**
     * May this grenade change the block? Never inside a Core region of kind spawn or safe with build denied; a thrower
     * must pass the same build check machines use (Core's protection probe); a dispenser or an offline thrower only
     * where no Core region denies building.
     */
    boolean mayChange(Impact impact, Block block, Material placed) {
        Player actor = impact.actor() != null && impact.actor().isOnline() ? impact.actor() : null;
        if (!flags(plugin).allowed(Key.GRENADES, actor, block.getLocation())) return false;
        for (Region region : plugin.core().area().regions().at(block.getLocation())) {
            if (MachineReach.guards(region)) return false;
            if (actor == null && Boolean.FALSE.equals(region.flags().get("build"))) return false;
        }
        return actor == null || plugin.core().priority().probe().mayPlace(actor, block, placed);
    }

    /** Cells where a living entity stands (feet to head), so no block is put into anyone. */
    private static Set<Long> occupied(World world, int x, int y, int z, int radius) {
        Set<Long> cells = new HashSet<>();
        Location centre = new Location(world, x + .5, y + .5, z + .5);
        double reach = radius + 2;
        for (Entity entity : Places.nearby(Entity.class, centre, reach, 12, reach, null, () -> world.getNearbyEntities(centre, reach, 12, reach))) {
            if (!(entity instanceof LivingEntity)) continue;
            BoundingBox box = entity.getBoundingBox();
            for (int bx = (int) Math.floor(box.getMinX()); bx <= (int) Math.floor(box.getMaxX() - 1e-6); bx++)
                for (int by = (int) Math.floor(box.getMinY()); by <= (int) Math.floor(box.getMaxY() - 1e-6); by++)
                    for (int bz = (int) Math.floor(box.getMinZ()); bz <= (int) Math.floor(box.getMaxZ() - 1e-6); bz++)
                        cells.add(cell(bx, by, bz));
        }
        return cells;
    }

    private static long cell(int x, int y, int z) { return (((long) x & 0x3ffffff) << 38) | (((long) z & 0x3ffffff) << 12) | (y & 0xfff); }

    private static void drop(World world, Location at, Material material, int count) {
        if (count <= 0 || material == null || !material.isItem()) return;
        int max = Math.max(1, material.getMaxStackSize());
        while (count > 0) {
            int n = Math.min(max, count);
            world.dropItem(at, new ItemStack(material, n));
            count -= n;
        }
    }

    private static Location centre(World world, int x, int y, int z) { return new Location(world, x + .5, y + .5, z + .5); }

    private void effects(World world, Location at, BlockData dust, Sound place) {
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, .35f, 1.7f);
        if (place != null) world.playSound(at, place, 1f, .8f);
        if (dust != null) plugin.core().particle().spawn(Particle.BLOCK, at.clone().add(0, .3, 0), 30, 1.2, .4, 1.2, 0, dust);
    }

    // ------------------------------------------------------------------ fill

    void fill(Impact impact) {
        GrenadeType type = impact.type();
        World world = impact.world();
        int radius = radius(type);
        FillPlan.Settings settings = new FillPlan.Settings(budget(type), radius, number(type.kind, "max-rise", 3, 1, 8), MAX_FALL);
        Set<Long> occupied = occupied(world, impact.x(), impact.y(), impact.z(), radius);
        Material material = type.material;
        FillPlan.Result plan = FillPlan.plan(new FillPlan.Ground() {
            @Override public boolean open(int x, int y, int z) { return openAt(world, x, y, z); }
            @Override public boolean allowed(int x, int y, int z) {
                return !occupied.contains(cell(x, y, z)) && mayChange(impact, world.getBlockAt(x, y, z), material);
            }
        }, impact.x(), impact.y(), impact.z(), settings);
        int dropped = plan.dropped(), placed = 0;
        Set<Long> done = new HashSet<>();
        for (FillPlan.Placement p : plan.placements()) {
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            Block below = block.getRelative(BlockFace.DOWN);
            if (!open(block) || (open(below) && !done.contains(cell(p.x(), p.y() - 1, p.z())))) { dropped++; continue; }
            block.setType(type == GrenadeType.FILL_GRASS && p.top() ? Material.GRASS_BLOCK : material, true);
            done.add(cell(p.x(), p.y(), p.z()));
            placed++;
        }
        Location at = centre(world, plan.groundX(), plan.groundY(), plan.groundZ());
        if (section(type.kind).getBoolean("drop-leftovers", true))
            drop(world, at, type.ingredient, FillPlan.returned(dropped, settings.blocks()));
        effects(world, at, (type == GrenadeType.FILL_GRASS ? Material.GRASS_BLOCK : material).createBlockData(),
                material.createBlockData().getSoundGroup().getPlaceSound());
        plugin.getLogger().fine("Fill grenade " + type.id() + ": " + placed + " placed, " + dropped + " dropped");
    }

    // ------------------------------------------------------------------ dig

    void dig(Impact impact) {
        GrenadeType type = impact.type();
        World world = impact.world();
        Set<Material> materials = digMaterials;
        DigPlan.Result plan = DigPlan.plan(new DigPlan.Ground() {
            @Override public boolean open(int x, int y, int z) { return openAt(world, x, y, z); }
            @Override public boolean diggable(int x, int y, int z) {
                if (!inHeight(world, y) || !loaded(world, x, z)) return false;
                Block block = world.getBlockAt(x, y, z);
                if (!materials.contains(block.getType())) return false;
                for (BlockFace face : new BlockFace[] {BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST})
                    if (liquid(block.getRelative(face))) return false;
                return mayChange(impact, block, block.getType());
            }
        }, impact.x(), impact.y(), impact.z(), new DigPlan.Settings(budget(type), radius(type), MAX_FALL));
        Map<Material, Integer> drops = new EnumMap<>(Material.class);
        ItemStack pickaxe = new ItemStack(Material.IRON_PICKAXE), shovel = new ItemStack(Material.IRON_SHOVEL);
        BlockData dust = null;
        int removed = 0;
        for (DigPlan.Removal r : plan.removals()) {
            Block block = world.getBlockAt(r.x(), r.y(), r.z());
            if (!materials.contains(block.getType())) continue;
            Block above = block.getRelative(BlockFace.UP);
            if (above.getType() != Material.AIR && above.getType() != Material.CAVE_AIR && open(above) && !liquid(above)) {
                if (!areaAllows(impact, above)) continue;
                for (ItemStack drop : above.getDrops()) drops.merge(drop.getType(), drop.getAmount(), Integer::sum);
                above.setType(Material.AIR, false);
            }
            Collection<ItemStack> got = block.getDrops(pickaxe);
            if (got.isEmpty()) got = block.getDrops(shovel);
            for (ItemStack drop : got) drops.merge(drop.getType(), drop.getAmount(), Integer::sum);
            if (dust == null) dust = block.getBlockData();
            block.setType(Material.AIR, true);
            removed++;
        }
        Location at = centre(world, plan.groundX(), plan.groundY(), plan.groundZ());
        for (var entry : drops.entrySet()) drop(world, at, entry.getKey(), entry.getValue());
        effects(world, at, dust != null ? dust : Material.GRAVEL.createBlockData(), Sound.BLOCK_GRAVEL_BREAK);
        plugin.getLogger().fine("Dig grenade: " + removed + " removed");
    }

    private static boolean liquid(Block block) {
        Material type = block.getType();
        if (type == Material.WATER || type == Material.LAVA || type == Material.BUBBLE_COLUMN) return true;
        return block.getBlockData() instanceof Waterlogged w && w.isWaterlogged();
    }

    // ------------------------------------------------------------------ growth and seeds

    private int[] ground(Impact impact) {
        World world = impact.world();
        int y = impact.y();
        for (int n = 0; n < MAX_FALL && openAt(world, impact.x(), y - 1, impact.z()); n++) y--;
        return new int[] {impact.x(), y, impact.z()};
    }

    private static final Set<String> CROPS = Set.of("WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "MELON_STEM", "PUMPKIN_STEM",
            "SWEET_BERRY_BUSH", "COCOA", "TORCHFLOWER_CROP", "PITCHER_CROP");

    void grow(Impact impact) {
        World world = impact.world();
        int[] g = ground(impact);
        int radius = radius(impact.type());
        List<GrowPlan.Target> targets = new ArrayList<>();
        Map<Long, Block> blocks = new HashMap<>();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (!FillPlan.inRadius(dx, dz, radius) || !loaded(world, g[0] + dx, g[2] + dz)) continue;
            for (int y = g[1] - 4; y <= g[1] + 3; y++) {
                if (!inHeight(world, y) || !inHeight(world, y + 1)) continue;
                Block block = world.getBlockAt(g[0] + dx, y, g[2] + dz);
                GrowPlan.Kind kind = growKind(block);
                if (kind == null) continue;
                Block target = kind == GrowPlan.Kind.PLANT ? block : block.getRelative(BlockFace.UP);
                if (!mayChange(impact, target, kind == GrowPlan.Kind.PLANT ? block.getType() : Material.DANDELION)) continue;
                if (kind == GrowPlan.Kind.GRASS && !spreadAllowed(impact, block)) continue;
                targets.add(new GrowPlan.Target(block.getX(), block.getY(), block.getZ(), kind));
                blocks.put(cell(block.getX(), block.getY(), block.getZ()), block);
            }
        }
        ConfigurationSection s = section(GrenadeType.Kind.GROWTH);
        GrowPlan.Settings settings = new GrowPlan.Settings(budget(impact.type()), s.getInt("grass-spots", 3), s.getDouble("dirt-to-grass-chance", 0.3));
        long seed = ((long) g[0] * 341873128712L) ^ ((long) g[2] * 132897987541L) ^ g[1] ^ world.getFullTime();
        int applied = 0;
        for (GrowPlan.Target t : GrowPlan.growth(targets, g[0], g[1], g[2], settings, seed)) {
            Block block = blocks.get(cell(t.x(), t.y(), t.z()));
            if (t.kind() == GrowPlan.Kind.DIRT && !areaAllows(impact, block)) continue;
            boolean ok = t.kind() == GrowPlan.Kind.DIRT ? setGrass(block) : fertilize(impact, block);
            if (!ok) continue;
            applied++;
            plugin.core().particle().spawn(Particle.HAPPY_VILLAGER, centre(world, t.x(), t.y() + 1, t.z()), 6, .4, .3, .4, 0, null);
        }
        Location at = centre(world, g[0], g[1], g[2]);
        effects(world, at, Material.MOSS_BLOCK.createBlockData(), Sound.ITEM_BONE_MEAL_USE);
        plugin.getLogger().fine("Growth grenade: " + applied + " applications");
    }

    // Bukkit fires BlockFertilizeEvent synchronously with the actual cells a sapling or grass would change.
    private Block fertilizedBlock;
    private Player fertilizer;

    private boolean fertilize(Impact impact, Block block) {
        fertilizedBlock = block;
        fertilizer = impact.actor() != null && impact.actor().isOnline() ? impact.actor() : null;
        try {
            return block.applyBoneMeal(BlockFace.UP);
        } finally {
            fertilizedBlock = null;
            fertilizer = null;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFertilize(org.bukkit.event.block.BlockFertilizeEvent event) {
        if (!event.getBlock().equals(fertilizedBlock) || flags(plugin) == PluginFlags.NONE) return;
        for (var change : event.getBlocks()) {
            if (!flags(plugin).allowed(Key.GRENADES, fertilizer, change.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private static boolean setGrass(Block block) {
        if (block.getType() != Material.DIRT) return false;
        block.setType(Material.GRASS_BLOCK, true);
        return true;
    }

    private boolean areaAllows(Impact impact, Block block) {
        Player actor = impact.actor() != null && impact.actor().isOnline() ? impact.actor() : null;
        return flags(plugin).allowed(Key.GRENADES, actor, block.getLocation());
    }

    /** Vanilla bone meal on grass spreads up to a few blocks: the corners of that area must be allowed too. */
    private boolean spreadAllowed(Impact impact, Block grass) {
        for (int[] d : new int[][] {{3, 3}, {3, -3}, {-3, 3}, {-3, -3}}) {
            Block corner = grass.getRelative(d[0], 1, d[1]);
            if (!mayChange(impact, corner, Material.DANDELION)) return false;
        }
        return true;
    }

    private static GrowPlan.Kind growKind(Block block) {
        Material type = block.getType();
        BlockData data = block.getBlockData();
        if (Tag.SAPLINGS.isTagged(type)) return GrowPlan.Kind.PLANT;
        if (CROPS.contains(type.name()) && data instanceof Ageable age && age.getAge() < age.getMaximumAge()) return GrowPlan.Kind.PLANT;
        Material above = block.getRelative(BlockFace.UP).getType();
        boolean air = above == Material.AIR || above == Material.CAVE_AIR;
        if (type == Material.GRASS_BLOCK && air) return GrowPlan.Kind.GRASS;
        if (type == Material.DIRT && air) {
            for (BlockFace face : new BlockFace[] {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST})
                if (block.getRelative(face).getType() == Material.GRASS_BLOCK) return GrowPlan.Kind.DIRT;
        }
        return null;
    }

    void seed(Impact impact) {
        World world = impact.world();
        Material crop = impact.type().material;
        int[] g = ground(impact);
        int radius = radius(impact.type());
        List<GrowPlan.Target> farmland = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (!FillPlan.inRadius(dx, dz, radius) || !loaded(world, g[0] + dx, g[2] + dz)) continue;
            for (int y = g[1] - 4; y <= g[1] + 3; y++) {
                if (!inHeight(world, y) || !inHeight(world, y + 1)) continue;
                Block block = world.getBlockAt(g[0] + dx, y, g[2] + dz);
                if (block.getType() != Material.FARMLAND) continue;
                Block above = block.getRelative(BlockFace.UP);
                if (above.getType() != Material.AIR || !mayChange(impact, above, crop)) continue;
                farmland.add(new GrowPlan.Target(above.getX(), above.getY(), above.getZ(), GrowPlan.Kind.PLANT));
            }
        }
        int planted = 0;
        for (GrowPlan.Target t : GrowPlan.seeds(farmland, g[0], g[1], g[2], budget(impact.type()))) {
            Block block = world.getBlockAt(t.x(), t.y(), t.z());
            if (block.getType() != Material.AIR) continue;
            block.setType(crop, true);
            planted++;
        }
        Location at = centre(world, g[0], g[1], g[2]);
        effects(world, at, Material.FARMLAND.createBlockData(), Sound.ITEM_CROP_PLANT);
        plugin.getLogger().fine("Seed grenade: " + planted + " planted");
    }

    // ------------------------------------------------------------------ light

    void light(Impact impact) {
        World world = impact.world();
        GrenadeType type = impact.type();
        ConfigurationSection s = section(type.kind);
        LightPlan.Settings settings = new LightPlan.Settings(budget(type), radius(type), s.getInt("light-below", 8), s.getInt("spacing", 4));
        int startY = impact.y();
        List<LightPlan.Spot> spots = LightPlan.plan(new LightPlan.Ground() {
            @Override public boolean air(int x, int y, int z) { return inHeight(world, y) && loaded(world, x, z) && Grenades.air(world.getBlockAt(x, y, z)); }
            @Override public boolean floor(int x, int y, int z) {
                if (!inHeight(world, y - 1)) return false;
                Block below = world.getBlockAt(x, y - 1, z);
                return below.getType().isSolid() && !liquid(below) && below.getBlockData().isFaceSturdy(BlockFace.UP, BlockSupport.CENTER)
                        && !(below.getState() instanceof org.bukkit.inventory.InventoryHolder);
            }
            @Override public int light(int x, int y, int z) { return world.getBlockAt(x, y, z).getLightFromBlocks(); }
            @Override public boolean allowed(int x, int y, int z) { return mayChange(impact, world.getBlockAt(x, y, z), Material.TORCH); }
        }, impact.x(), startY, impact.z(), settings);
        int placed = 0;
        for (LightPlan.Spot spot : spots) {
            Block block = world.getBlockAt(spot.x(), spot.y(), spot.z());
            if (!air(block)) continue;
            block.setType(Material.TORCH, true);
            placed++;
        }
        Location at = centre(world, impact.x(), impact.y(), impact.z());
        if (s.getBoolean("drop-leftovers", true)) drop(world, at, Material.TORCH, FillPlan.returned(settings.torches() - placed, settings.torches()));
        effects(world, at, Material.GLOWSTONE.createBlockData(), Sound.BLOCK_WOOD_PLACE);
        plugin.getLogger().fine("Light grenade: " + placed + " torches");
    }

    private static boolean air(Block block) {
        Material type = block.getType();
        return type == Material.AIR || type == Material.CAVE_AIR;
    }

    /** Distinct item names the guide lists (for tests). */
    static Set<String> ingredients() {
        Set<String> names = new LinkedHashSet<>();
        for (GrenadeType type : GrenadeType.values()) names.add(type.ingredient.name().toLowerCase(Locale.ROOT).replace('_', '-'));
        return names;
    }
}
