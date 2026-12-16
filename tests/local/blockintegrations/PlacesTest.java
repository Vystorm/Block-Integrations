package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import Vystorm.vystorm_core.schedule.TaskGroup;
import java.util.Collection;
import java.util.List;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

/** The Folia guard: chunks of another region count as not loaded; Paper reads exactly as before. */
class PlacesTest {

    /** On "Folia" this thread owns x < 32 (chunks 0 and 1); chunk 2 and up belong to another region. */
    private static MockedStatic<TaskGroup> folia(boolean folia) {
        MockedStatic<TaskGroup> tasks = mockStatic(TaskGroup.class);
        tasks.when(TaskGroup::regionThreaded).thenReturn(folia);
        tasks.when(() -> TaskGroup.owns(any(Location.class))).thenAnswer(call -> ((Location) call.getArgument(0)).getX() < 32);
        return tasks;
    }

    private static World world() {
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        return world;
    }

    @Test
    void paperReadsEveryLoadedChunk() {
        try (MockedStatic<TaskGroup> ignored = folia(false)) {
            World world = world();
            assertTrue(Places.readable(world, 0, 0));
            assertTrue(Places.readable(world, 5, 0));
            when(world.isChunkLoaded(7, 0)).thenReturn(false);
            assertFalse(Places.readable(world, 7, 0));
        }
    }

    @Test
    void foliaTreatsChunksOfAnotherRegionAsNotLoaded() {
        try (MockedStatic<TaskGroup> ignored = folia(true)) {
            World world = world();
            assertTrue(Places.readable(world, 1, 0));
            assertFalse(Places.readable(world, 2, 0));
        }
    }

    @Test
    void paperUsesTheNormalEntityQuery() {
        try (MockedStatic<TaskGroup> ignored = folia(false)) {
            World world = world();
            Entity normal = mock(Entity.class);
            Collection<Entity> found = Places.nearby(Entity.class, new Location(world, 30, 64, 8), 10, 10, 10, null, () -> List.of(normal));
            assertEquals(List.of(normal), List.copyOf(found));
            verify(world, never()).getChunkAt(anyInt(), anyInt());
        }
    }

    @Test
    void foliaUsesTheNormalQueryWhenTheBoxIsOwned() {
        try (MockedStatic<TaskGroup> ignored = folia(true)) {
            World world = world();
            Entity normal = mock(Entity.class);
            Collection<Entity> found = Places.nearby(Entity.class, new Location(world, 8, 64, 8), 4, 4, 4, null, () -> List.of(normal));
            assertEquals(List.of(normal), List.copyOf(found));
        }
    }

    @Test
    void foliaSearchesOnlyOwnedChunksWhenTheBoxCrossesARegionBorder() {
        try (MockedStatic<TaskGroup> ignored = folia(true)) {
            World world = world();
            Chunk own = mock(Chunk.class), foreign = mock(Chunk.class);
            ExperienceOrb near = orb(world, 28, 64, 8), far = orb(world, 10, 64, 8);
            Zombie zombie = mock(Zombie.class);
            when(zombie.getLocation()).thenReturn(new Location(world, 29, 64, 8));
            when(own.getEntities()).thenReturn(new Entity[] {near, far, zombie});
            when(world.getChunkAt(1, 0)).thenReturn(own);
            when(world.getChunkAt(2, 0)).thenReturn(foreign);
            Collection<ExperienceOrb> found = Places.nearby(ExperienceOrb.class, new Location(world, 30, 64, 8), 6, 6, 6, null,
                    () -> { throw new AssertionError("the normal query would fail across the border"); });
            assertEquals(List.of(near), List.copyOf(found));
            verify(world, never()).getChunkAt(2, 0);
            verify(foreign, never()).getEntities();
        }
    }

    private static ExperienceOrb orb(World world, double x, double y, double z) {
        ExperienceOrb orb = mock(ExperienceOrb.class);
        when(orb.getLocation()).thenReturn(new Location(world, x, y, z));
        return orb;
    }
}
