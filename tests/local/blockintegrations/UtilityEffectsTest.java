package local.blockintegrations;

import Vystorm.vystorm_core.API;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.enchantment.*;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UtilityEffectsTest {
    final BlockIntegrations plugin = TestCore.context();
    final Block block = mock(Block.class);
    final World world = mock(World.class);
    final Location at = new Location(world, 8, 64, 8);
    final Player player = mock(Player.class);
    final YamlConfiguration config = new YamlConfiguration();
    UtilityUpgradeManager manager;

    @BeforeEach void setUp() {
        when(plugin.core()).thenReturn(mock(API.class, RETURNS_DEEP_STUBS));
        when(plugin.getConfig()).thenReturn(config);
        when(block.getWorld()).thenReturn(world);
        when(block.getLocation()).thenReturn(at);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        manager = spy(new UtilityUpgradeManager(plugin));
        doReturn(true).when(manager).region(at, at);
    }

    @Test void plainDispenserAndUnrecognizedItemsKeepNativeDispensing() {
        BlockDispenseEvent event = mock(BlockDispenseEvent.class);
        when(event.getBlock()).thenReturn(block);
        doReturn(FakeItems.stack(Material.WHEAT_SEEDS, 1)).when(event).getItem();
        doReturn(0).when(manager).tier(block, UtilityUpgrade.PLANTER);
        manager.dispense(event);
        doReturn(2).when(manager).tier(block, UtilityUpgrade.PLANTER);
        doReturn(FakeItems.stack(Material.ARROW, 1)).when(event).getItem();
        manager.dispense(event);
        verify(event, never()).setCancelled(anyBoolean());
        verifyNoInteractions(manager.tasks);
    }

    @Test void planterConsumesOneSeedOnlyAfterBothBuildChecksPass() {
        var crop = mock(Block.class);
        var soil = mock(Block.class);
        var facing = mock(org.bukkit.block.data.Directional.class);
        var tile = mock(Dispenser.class);
        var data = mock(org.bukkit.persistence.PersistentDataContainer.class);
        var inventory = mock(org.bukkit.inventory.Inventory.class);
        var id = UUID.randomUUID();
        var seed = FakeItems.stack(Material.WHEAT_SEEDS, 1);
        when(block.getBlockData()).thenReturn(facing);
        when(facing.getFacing()).thenReturn(BlockFace.NORTH);
        when(block.getRelative(BlockFace.NORTH)).thenReturn(crop);
        when(crop.getRelative(BlockFace.DOWN)).thenReturn(soil);
        when(soil.getType()).thenReturn(Material.FARMLAND);
        when(crop.isEmpty()).thenReturn(true);
        when(crop.getWorld()).thenReturn(world);
        when(crop.getY()).thenReturn(64);
        when(crop.getLocation()).thenReturn(at);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(block.getState()).thenReturn(tile);
        when(tile.getPersistentDataContainer()).thenReturn(data);
        when(data.get(any(), eq(org.bukkit.persistence.PersistentDataType.STRING))).thenReturn(id.toString());
        when(tile.getInventory()).thenReturn(inventory);
        doReturn(1).when(manager).tier(block, UtilityUpgrade.PLANTER);
        var next = new ArrayList<Runnable>();
        doAnswer(call -> { next.add(call.getArgument(1)); return null; }).when(manager.tasks).region(any(org.bukkit.Location.class), any(Runnable.class));
        // Core's protection probe (0.91.0) answers the build checks; nothing is placed by asking
        var probe = mock(Vystorm.vystorm_core._coreMethods.eventRegulator.ProtectionProbeInterface.class);
        when(plugin.core().priority().probe()).thenReturn(probe);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
            when(probe.mayPlace(eq(player), eq(block), nullable(Material.class))).thenReturn(true);
            var first = new BlockDispenseEvent(block, seed, new org.bukkit.util.Vector());
            manager.dispense(first);
            assertTrue(first.isCancelled());
            next.getFirst().run();
            verifyNoInteractions(inventory);
            verify(crop, never()).setType(any());

            when(probe.mayPlace(player, crop, Material.WHEAT_SEEDS)).thenReturn(true);
            manager.dispense(new BlockDispenseEvent(block, seed, new org.bukkit.util.Vector()));
            next.getLast().run();
            verify(inventory).removeItem(argThat((ItemStack item) -> item.getType() == Material.WHEAT_SEEDS && item.getAmount() == 1));
            verify(crop).setType(Material.WHEAT);
        }
    }

    @Test void guardUsesHiveResidentsAndSkipsPlayersPetsAndProtectedMonsters() {
        Bee resident = mock(Bee.class);
        Beehive hive = mock(Beehive.class);
        when(block.getState()).thenReturn(hive);
        when(hive.getEntityCount()).thenReturn(1);
        when(hive.releaseEntities()).thenReturn(List.of(resident));
        var pet = mock(Wolf.class);
        var monster = mock(Zombie.class);
        var protectedMob = mock(Skeleton.class);
        when(pet.isTamed()).thenReturn(true);
        var protectedLocation = at.clone().add(1, 0, 0);
        for (LivingEntity entity : List.of(player, pet, monster, protectedMob)) {
            when(entity.isValid()).thenReturn(true);
            when(entity.getWorld()).thenReturn(world);
            when(entity.getLocation()).thenReturn(at);
        }
        when(protectedMob.getLocation()).thenReturn(protectedLocation);
        doReturn(false).when(manager).region(at, protectedLocation);
        when(world.getNearbyEntities(at, 6, 6, 6)).thenReturn(List.of(player, pet, protectedMob, monster));
        when(resident.hasLineOfSight(any(Entity.class))).thenReturn(true);
        Set<Bee> defending = new HashSet<>();
        new GuardBees(manager).defend(block, 1, defending);
        assertEquals(Set.of(resident), defending);
        verify(resident).setHive(at);
        verify(resident).setTarget(monster);
    }

    // Paper resolves its static enchantment constants on first use, even for a Mockito instance.
    private static Enchantment mockEnchantment() {
        ClassLoader loader = Enchantment.class.getClassLoader();
        var access = mock(io.papermc.paper.registry.RegistryAccess.class, invocation ->
                java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{Registry.class}, (proxy, method, args) -> null));
        try (var registry = mockStatic(io.papermc.paper.registry.RegistryAccess.class)) {
            registry.when(io.papermc.paper.registry.RegistryAccess::registryAccess).thenReturn(access);
            return mock(Enchantment.class);
        }
    }

    @Test void levelHundredOfferAwardsTheShownCappedEnchantmentEvenWithAnEmptyVanillaRoll() {
        doReturn(2).when(manager).tier(block, UtilityUpgrade.TABLE);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        Block shelf = mock(Block.class);
        when(shelf.getType()).thenReturn(Material.BOOKSHELF);
        when(block.getRelative(anyInt(), anyInt(), anyInt())).thenReturn(shelf);
        when(plugin.on(Feature.OVERENCHANT)).thenReturn(true);
        Enchantment enchant = mockEnchantment();
        when(enchant.getKey()).thenReturn(NamespacedKey.minecraft("sharpness"));
        when(enchant.getMaxLevel()).thenReturn(5);
        config.set("enchanting-tables.caps.minecraft:sharpness", 6);
        ItemStack item = FakeItems.stack(Material.IRON_SWORD, 1);
        PrepareItemEnchantEvent prepare = mock(PrepareItemEnchantEvent.class);
        var offer = new EnchantmentOffer(enchant, 5, 30);
        when(prepare.getOffers()).thenReturn(new EnchantmentOffer[]{null, null, offer});
        when(prepare.getEnchanter()).thenReturn(player);
        when(prepare.getItem()).thenReturn(item);
        when(prepare.getEnchantBlock()).thenReturn(block);
        manager.prepare(prepare);
        assertEquals(100, offer.getCost());
        assertEquals(6, offer.getEnchantmentLevel());

        EnchantItemEvent event = mock(EnchantItemEvent.class);
        when(event.getEnchanter()).thenReturn(player);
        when(event.getEnchantBlock()).thenReturn(block);
        when(event.getEnchantmentHint()).thenReturn(enchant);
        when(event.getItem()).thenReturn(item);
        when(event.whichButton()).thenReturn(2);
        when(event.getExpLevelCost()).thenReturn(100);
        Map<Enchantment,Integer> result = new HashMap<>();
        when(event.getEnchantsToAdd()).thenReturn(result);
        manager.enchant(event);
        assertEquals(Map.of(enchant, 6), result);
        when(shelf.getType()).thenReturn(Material.AIR);
        manager.enchant(event);
        verify(event).setCancelled(true);
    }
}
