package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.region.Region;
import Vystorm.vystorm_core.region.RegionService;
import Vystorm.vystorm_core.region.RegionShape;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.ExperienceOrb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Machines that act at a distance stay out of Vystorm Protect areas (Core regions of kind spawn or safe with the
 * build flag denied) unless they stand inside the same area. Uses Core's real region register.
 */
class MachineReachTest {
    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final List<String[]> registered = new ArrayList<>();
    /** org.bukkit.Sound needs a server registry: the tests count the sound calls instead. */
    private int sounds;
    private final Harvester.Particles QUIET_HARVEST = new Harvester.Particles() {
        @Override public void spawn(Location at) {}
        @Override public void sound(World w, Location at) { sounds++; }
    };
    private final XpCollector.Particles QUIET_XP = new XpCollector.Particles() {
        @Override public void spawn(Location at) {}
        @Override public void sound(World w, Location at) { sounds++; }
    };

    MachineReachTest() {
        when(world.getUID()).thenReturn(worldId);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    }

    @AfterEach void forgetRegions() {
        for (String[] key : registered) RegionService.get().unregister(key[0], key[1]);
    }

    /** Box x/z 0..10, all heights. */
    private Region area(String kind, String id, Map<String, Boolean> flags) {
        Region region = Region.of(kind, id, new RegionShape.Box(worldId, 0, -64, 0, 10, 320, 10)).withFlags(flags);
        RegionService.get().register(null, region);
        registered.add(new String[] {kind, id});
        return region;
    }

    private Location at(int x, int z) { return new Location(world, x, 64, z); }

    @Test void onlySpawnAndSafeAreasThatDenyBuildingGuard() {
        RegionShape box = new RegionShape.Box(worldId, 0, 0, 0, 1, 1, 1);
        assertTrue(MachineReach.guards(Region.of("spawn", "a", box).withFlags(Map.of("build", false))));
        assertTrue(MachineReach.guards(Region.of("safe", "a", box).withFlags(Map.of("build", false))));
        assertFalse(MachineReach.guards(Region.of("spawn", "a", box).withFlags(Map.of("build", true))));
        assertFalse(MachineReach.guards(Region.of("safe", "a", box)), "safe preset leaves building to inherit");
        assertFalse(MachineReach.guards(Region.of("city", "a", box).withFlags(Map.of("build", false))));
        assertFalse(MachineReach.guards(Region.of("estate", "a", box).withFlags(Map.of("build", false))));
    }

    @Test void machineOutsideCannotReachInAndMachineInsideKeepsItsOwnArea() {
        area("spawn", "vprotect.spawn", Map.of("build", false));
        MachineReach outside = new MachineReach(RegionService.get(), at(12, 5));
        assertTrue(outside.shut(at(10, 5)));
        assertTrue(outside.shut(at(0, 0)));
        assertFalse(outside.shut(at(11, 5)));
        MachineReach inside = new MachineReach(RegionService.get(), at(5, 5));
        assertFalse(inside.shut(at(10, 5)));
        assertFalse(inside.shut(at(14, 5)));
    }

    @Test void standingInOneProtectedAreaDoesNotOpenAnother() {
        area("spawn", "vprotect.spawn", Map.of("build", false));
        Region other = Region.of("safe", "vprotect.market", new RegionShape.Box(worldId, 20, -64, 0, 30, 320, 10))
                .withFlags(Map.of("build", false));
        RegionService.get().register(null, other);
        registered.add(new String[] {"safe", "vprotect.market"});
        MachineReach inSpawn = new MachineReach(RegionService.get(), at(9, 5));
        assertFalse(inSpawn.shut(at(5, 5)));
        assertTrue(inSpawn.shut(at(21, 5)));
        assertEquals(Set.of("spawn:vprotect.spawn"), inSpawn.home());
    }

    @Test void areasThatAllowBuildingOrOtherKindsDoNotStopMachines() {
        area("spawn", "vprotect.open", Map.of("build", true));
        area("city", "town", Map.of("build", false));
        area("safe", "vprotect.inherit", Map.of("pvp", false));
        assertFalse(new MachineReach(RegionService.get(), at(12, 5)).shut(at(5, 5)));
    }

    @Test void harvesterOutsideTheSpawnLeavesCropsInsideAndHarvestsTheRest() {
        area("spawn", "vprotect.spawn", Map.of("build", false));
        Map<Long, Block> crops = field();
        Block composter = composter(13, 5);
        int harvested = Harvester.run(TestCore.api(), composter, 3, false, false, HarvestProfile.ALL, QUIET_HARVEST);
        for (var entry : crops.entrySet()) {
            int x = (int) (entry.getKey() >> 32), z = entry.getKey().intValue();
            boolean scanned = Math.abs(x - 13) <= 3 && Math.abs(z - 5) <= 3 && !(x == 13 && z == 5);
            if (scanned && x > 10) verify(entry.getValue()).setType(Material.AIR, true);
            else verify(entry.getValue(), never()).setType(any(), anyBoolean());
        }
        assertEquals(6 * 7 - 1, harvested, "columns 11..16 of 7 rows, without the composter's own cell");
        assertEquals(1, sounds);
    }

    @Test void harvesterPlacedInsideTheSpawnByStaffKeepsWorking() {
        area("spawn", "vprotect.spawn", Map.of("build", false));
        Map<Long, Block> crops = field();
        Block composter = composter(8, 5);
        int harvested = Harvester.run(TestCore.api(), composter, 3, false, false, HarvestProfile.ALL, QUIET_HARVEST);
        assertEquals(7 * 7 - 1, harvested);
        for (var entry : crops.entrySet()) {
            int x = (int) (entry.getKey() >> 32), z = entry.getKey().intValue();
            if (x == 8 && z == 5) continue;
            if (Math.abs(x - 8) <= 3 && Math.abs(z - 5) <= 3) verify(entry.getValue()).setType(Material.AIR, true);
        }
    }

    @Test void xpCollectorOutsideTheSpawnLeavesOrbsInside() {
        area("spawn", "vprotect.spawn", Map.of("build", false));
        ExperienceOrb inside = orb(9, 5), outside = orb(14, 5);
        when(world.getNearbyEntities(any(Location.class), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(inside, outside));
        Block table = mock(Block.class);
        when(table.getWorld()).thenReturn(world);
        when(table.getLocation()).thenAnswer(call -> new Location(world, 13, 64, 5));
        int stored = XpCollector.run(TestCore.api(), table, 8, 0, 1000, 0.0D, null, QUIET_XP);
        assertEquals(5, stored);
        verify(inside, never()).remove();
        verify(outside).remove();
        when(table.getLocation()).thenAnswer(call -> new Location(world, 7, 64, 5));
        assertEquals(10, XpCollector.run(TestCore.api(), table, 8, 0, 1000, 0.0D, null, QUIET_XP));
    }

    private ExperienceOrb orb(int x, int z) {
        ExperienceOrb orb = mock(ExperienceOrb.class);
        when(orb.isValid()).thenReturn(true);
        when(orb.getLocation()).thenAnswer(call -> new Location(world, x + .5, 64, z + .5));
        when(orb.getExperience()).thenReturn(5);
        when(orb.getCount()).thenReturn(1);
        when(orb.getSpawnReason()).thenReturn(ExperienceOrb.SpawnReason.UNKNOWN);
        return orb;
    }

    /** Ripe wheat on every cell of x -5..20, z 0..10 at y 64; air elsewhere. */
    private Map<Long, Block> field() {
        Map<Long, Block> crops = new java.util.HashMap<>();
        Block air = mock(Block.class);
        when(air.getType()).thenReturn(Material.AIR);
        Ageable ripe = mock(Ageable.class);
        when(ripe.getMaterial()).thenReturn(Material.WHEAT);
        when(ripe.getAge()).thenReturn(7);
        when(ripe.getMaximumAge()).thenReturn(7);
        for (int x = -5; x <= 20; x++) for (int z = 0; z <= 10; z++) {
            Block crop = mock(Block.class);
            int cx = x, cz = z;
            when(crop.getType()).thenReturn(Material.WHEAT);
            when(crop.getBlockData()).thenReturn(ripe);
            when(crop.getDrops()).thenReturn(List.of());
            when(crop.getWorld()).thenReturn(world);
            when(crop.getLocation()).thenAnswer(call -> new Location(world, cx, 64, cz));
            crops.put(((long) x << 32) | (z & 0xffffffffL), crop);
        }
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
            int x = call.getArgument(0), y = call.getArgument(1), z = call.getArgument(2);
            Block crop = y == 64 ? crops.get(((long) x << 32) | (z & 0xffffffffL)) : null;
            return crop == null ? air : crop;
        });
        return crops;
    }

    private Block composter(int x, int z) {
        Block composter = mock(Block.class), neighbour = mock(Block.class);
        when(composter.getWorld()).thenReturn(world);
        when(composter.getX()).thenReturn(x);
        when(composter.getY()).thenReturn(64);
        when(composter.getZ()).thenReturn(z);
        when(composter.getLocation()).thenAnswer(call -> new Location(world, x, 64, z));
        when(composter.getRelative(any(BlockFace.class))).thenReturn(neighbour);
        when(neighbour.getRelative(any(BlockFace.class))).thenReturn(neighbour);
        when(composter.getType()).thenReturn(Material.COMPOSTER);
        // The composter's own cell holds no crop.
        Block own = world.getBlockAt(x, 64, z);
        when(own.getType()).thenReturn(Material.COMPOSTER);
        return composter;
    }
}
