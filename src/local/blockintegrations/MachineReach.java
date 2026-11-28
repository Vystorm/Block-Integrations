package local.blockintegrations;

import Vystorm.vystorm_core.region.Region;
import Vystorm.vystorm_core.region.RegionService;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.bukkit.Location;

/**
 * Where a machine that acts at a distance may reach: never into a protected area (a Core region of kind
 * {@code spawn} or {@code safe} whose {@code build} flag is denied, as Vystorm Protect publishes them) unless the
 * machine itself stands in that same area (placed there by staff). One region lookup for the machine per scan; a
 * target costs one {@link RegionService#at} call, a chunk-indexed map read, which the city check already made.
 */
final class MachineReach {
    static final Set<String> KINDS = Set.of("spawn", "safe");

    private final RegionService regions;
    private final List<Region> atOrigin;
    private final Set<String> home;

    MachineReach(RegionService regions, Location origin) {
        this.regions = regions;
        this.atOrigin = regions.at(origin);
        Set<String> keys = new HashSet<>();
        for (Region region : atOrigin) if (guards(region)) keys.add(region.key());
        this.home = Set.copyOf(keys);
    }

    /** A region that keeps outside machines out. */
    static boolean guards(Region region) {
        return KINDS.contains(region.kind()) && Boolean.FALSE.equals(region.flags().get("build"));
    }

    /** Keys of the protected areas the machine stands in. */
    Set<String> home() { return home; }

    /** City the machine stands in, from the same lookup. */
    Optional<String> city() { return city(atOrigin); }

    /** The regions at a target, for {@link #shut(List)} and {@link #city(List)} from one lookup. */
    List<Region> at(Location target) { return regions.at(target); }

    /** True when the target lies in a protected area the machine does not stand in. */
    boolean shut(List<Region> atTarget) {
        for (Region region : atTarget) if (guards(region) && !home.contains(region.key())) return true;
        return false;
    }

    boolean shut(Location target) { return shut(regions.at(target)); }

    /** Highest-priority city among regions ordered as {@link RegionService#at} returns them. */
    static Optional<String> city(List<Region> at) {
        for (Region region : at) if (region.kind().equals("city")) return Optional.of(region.id());
        return Optional.empty();
    }
}
