package local.blockintegrations;

import java.util.EnumMap;
import java.util.Map;

final class Combo {
    final BlockKey key;
    final ComboType type;
    private final Map<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
    private final int maximumLevel;
    /** Builder (since 2.20.0; {@code null} for older combos until someone uses them). Only the web page uses it. */
    private java.util.UUID owner;

    Combo(BlockKey key, ComboType type, Map<ComboUpgrade, Integer> storedLevels,
            int maximumLevel) {
        this.key = key;
        this.type = type;
        this.maximumLevel = Math.max(1, maximumLevel);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            int stored = storedLevels.getOrDefault(upgrade, 0);
            levels.put(upgrade, type.supports(upgrade)
                    ? Math.max(0, Math.min(this.maximumLevel, stored)) : 0);
        }
    }

    /** Player-given warp pad name; {@code null} shows the coordinates. */
    private String name;
    /** XP points held by an XP collector. */
    private int storedXp;
    private HarvestProfile harvestProfile = HarvestProfile.ALL;

    HarvestProfile harvestProfile() {
        return harvestProfile;
    }

    void harvestProfile(HarvestProfile profile) {
        harvestProfile = profile == null ? HarvestProfile.ALL : profile;
    }

    /** Item vacuum: the owner switched it to automatic (2.49.0); it runs only while vacuum.automatic.enabled is on. */
    private boolean automatic;
    /** Item vacuum: game time of the last automatic run ({@code -1} = none this server session) and what it moved. */
    private long lastAutoRun = -1L;
    private int lastAutoMoved;

    boolean automatic() {
        return automatic;
    }

    void automatic(boolean automatic) {
        this.automatic = automatic;
    }

    long lastAutoRun() {
        return lastAutoRun;
    }

    int lastAutoMoved() {
        return lastAutoMoved;
    }

    void autoRan(long gameTime, int moved) {
        lastAutoRun = gameTime;
        lastAutoMoved = Math.max(0, moved);
    }

    /** Warp pad: the owner made it public (2.46.0); it counts only while the switch is on. */
    private boolean publicPad;
    /** Warp pad: players who may travel to this one pad only (2.46.0), next to the owner's guests for all pads. */
    private final java.util.Set<java.util.UUID> padGuests = new java.util.concurrent.CopyOnWriteArraySet<>();

    boolean publicPad() {
        return publicPad;
    }

    void publicPad(boolean publicPad) {
        this.publicPad = publicPad;
    }

    /** Mutable: changed through {@link WarpPads#share}. */
    java.util.Set<java.util.UUID> padGuests() {
        return padGuests;
    }

    String name() {
        return name;
    }

    void name(String name) {
        this.name = name;
    }

    int storedXp() {
        return storedXp;
    }

    void storedXp(int storedXp) {
        this.storedXp = Math.max(0, storedXp);
    }

    java.util.UUID owner() {
        return owner;
    }

    void owner(java.util.UUID owner) {
        this.owner = owner;
    }

    int level(ComboUpgrade upgrade) {
        return levels.getOrDefault(upgrade, 0);
    }

    boolean upgrade(ComboUpgrade upgrade) { return upgrade(upgrade, maximumLevel, () -> true); }

    boolean upgrade(ComboUpgrade upgrade, int liveCap, java.util.function.BooleanSupplier payment) {
        if (!type.supports(upgrade) || level(upgrade) >= liveCap || !payment.getAsBoolean()) {
            return false;
        }
        levels.put(upgrade, level(upgrade) + 1);
        return true;
    }
}
