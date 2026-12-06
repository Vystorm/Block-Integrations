package local.blockintegrations;

import Vystorm.vystorm_core._uiMethods.settings.ConfigEditorInterface;
import Vystorm.vystorm_core.lang.Lang;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * Makes the whole {@code config.yml} editable in Core's admin config editor ({@code /vadmin config}).
 * Labels reuse the texts of the settings sections ({@code settings.option.<path>.label/description}).
 */
final class BlockConfigEditor {
    /** A labelled key; {@code min} is NaN when the key has no slider range. */
    record Entry(String path, double min, double max, double step) {
        boolean ranged() { return !Double.isNaN(min); }
    }

    static final List<Entry> ENTRIES = List.of(
            range("workstations.extra-base-xp-cost", 1, 100000, 1),
            range("workstations.strength-base-xp-cost", 1, 100000, 1),
            range("workstations.duration-base-xp-cost", 1, 100000, 1),
            label("anvils.enabled"),
            range("anvils.base-xp-cost", 1, 100000, 1),
            range("anvils.unbreakable-xp-cost", 1, 1000000, 1),
            label("traps.enabled"),
            label("traps.default-automatic"),
            range("traps.default-cooldown-seconds", 10, 15, 5),
            range("traps.throw-power", 0.5, 3.0, 0.1),
            range("traps.sling-power", 0.5, 3.0, 0.1),
            range("traps.sling-lift", 0.2, 2.0, 0.1),
            range("traps.spike-damage", 0, 40, 0.5),
            range("grenades.max-per-tick", 1, 64, 1),
            range("grenades.fill.blocks", 1, 256, 1),
            range("grenades.fill.radius", 1, 8, 1),
            range("grenades.fill.max-rise", 1, 8, 1),
            range("grenades.dig.blocks", 1, 256, 1),
            range("grenades.dig.radius", 1, 8, 1),
            range("grenades.growth.applications", 1, 256, 1),
            range("grenades.seeds.plants", 1, 256, 1),
            range("grenades.light.torches", 1, 64, 1),
            range("grenades.light.light-below", 1, 15, 1),
            range("radius", 1, 32, 1),
            range("cooldown-ticks", 0, 200, 1),
            label("include-trapped-chests"),
            label("messages.show-when-nothing-moved"),
            range("vacuum.radius", 1, 32, 1),
            range("vacuum.cooldown-ticks", 0, 200, 1),
            label("vacuum.messages.show-when-nothing-moved"),
            range("vacuum.automatic.interval-ticks", 20, 12000, 1),
            range("vacuum.automatic.max-per-player", 0, 1000, 1),
            range("vacuum.automatic.player-distance", 0, 256, 1),
            range("vacuum.automatic.max-millis-per-tick", 0.1, 20.0, 0.1),
            range("combos.harvester.storage-slots", 0, 54, 9),
            range("launcher.velocity", 0.1, 4.0, 0.01),
            range("launcher.minimum-upward-velocity", 0.0, 2.0, 0.01),
            range("launcher.cooldown-ticks", 0, 200, 1),
            label("launcher.play-sound"),
            range("booster.velocity", 0.1, 3.0, 0.01),
            range("booster.cooldown-ticks", 0, 200, 1),
            label("booster.play-sound"),
            label("booster.prevent-ice-melting"),
            range("float-launcher.velocity", 0.1, 4.0, 0.01),
            range("float-launcher.levitation-duration-ticks", 1, 1200, 1),
            range("float-launcher.levitation-amplifier", 0, 10, 1),
            range("float-launcher.cooldown-ticks", 0, 400, 1),
            label("float-launcher.play-sound"),
            label("combos.enabled"),
            range("combos.upgrades.maximum-level", 1, 10, 1),
            range("combos.scaling.cooldown-reduction-per-level", 0.0, 0.1, 0.001),
            range("combos.scaling.minimum-cooldown-ticks", 0, 100, 1),
            range("combos.heal.amount", 0.1, 20.0, 0.1),
            range("combos.heal.aura-radius", 1, 32, 1),
            range("combos.heal.pulse-cooldown-ticks", 1, 1200, 1),
            range("combos.heal.damage-cooldown-ticks", 0, 1200, 1),
            range("combos.heal.minimum-distance", 1, 64, 1),
            label("combos.heal.play-particles"),
            label("towers.play-sound"),
            label("combos.harvester.play-sound"),
            label("combos.xp-collector.play-sound"),
            label("combos.heal.play-sound"),
            label("combos.warp-pad.enabled"),
            range("combos.warp-pad.base-distance", 8, 10000, 1),
            range("combos.warp-pad.distance-per-level", 0, 2000, 1),
            range("combos.warp-pad.cooldown-ticks", 0, 1200, 1),
            range("combos.warp-pad.max-per-player", 0, 100, 1),
            label("combos.warp-pad.public.enabled"),
            range("combos.warp-pad.public.max-per-player", -1, 100, 1),
            label("combos.warp-pad.play-particles"),
            label("combos.xp-collector.enabled"),
            range("combos.xp-collector.radius", 1, 16, 1),
            range("combos.xp-collector.capacity", 10, 100000, 1),
            range("combos.xp-collector.capacity-per-level", 0, 100000, 1),
            range("combos.xp-collector.player-safe-radius", 0.0, 16.0, 0.5),
            label("combos.xp-collector.play-particles"),
            label("towers.enabled"),
            range("towers.upgrades.maximum-level", 1, 10, 1),
            range("towers.max-per-player", 0, 100, 1),
            range("towers.attack-task-period-ticks", 1, 20, 1),
            label("towers.pause-when-loot-full"),
            label("towers.experience.require-nearby-player"),
            range("towers.experience.player-radius", 8.0, 128.0, 0.5),
            label("towers.experience.spawner-mobs"),
            label("towers.targeting.line-of-sight"),
            label("towers.targeting.ignore-named-mobs"),
            label("towers.loot.capture-nearby-plugin-drops"),
            label("towers.loot.drop-contents-when-broken"),
            label("furnaces.enabled"),
            range("furnaces.upgrades.maximum-level", 1, 10, 1),
            range("furnaces.speed-multiplier-per-level", 0.0, 1.0, 0.005),
            range("furnaces.fuel-efficiency-per-level", 0.0, 2.0, 0.005),
            range("furnaces.bonus-yield-chance-per-level", 0.0, 1.0, 0.001),
            range("furnaces.xp-boost-per-level", 0.0, 2.0, 0.01));

    /** 2.51.0: the fuel machines; also their settings section (BlockIntegrations.registerFuelMachineSettings). */
    static final List<Entry> FUEL_ENTRIES = List.of(
            label("chunk-loader.enabled"),
            range("chunk-loader.max-per-player", 0, 100, 1),
            range("chunk-loader.max-range", 1, 9, 2),
            range("chunk-loader.server-chunk-cap", 0, 10000, 10),
            range("chunk-loader.tickets-per-tick", 1, 64, 1),
            range("chunk-loader.fuel-slots", 0, 54, 9),
            range("chunk-loader.xp-per-chunk-minute", 0.01, 10.0, 0.01),
            range("chunk-loader.capacity", 1, 1000000, 1),
            range("chunk-loader.capacity-per-level", 0, 1000000, 1),
            range("chunk-loader.efficiency-per-level", 0.0, 0.1, 0.01),
            range("chunk-loader.efficiency-floor", 0.1, 1.0, 0.05),
            label("chunk-loader.play-particles"),
            label("chunk-loader.player-mode.enabled"),
            range("chunk-loader.player-mode.fuel-factor", 1, 100, 1),
            range("chunk-loader.player-mode.unlock-cost", 0, 100000, 100),
            range("chunk-loader.player-mode.max-per-player", 0, 100, 1),
            range("chunk-loader.player-mode.server-cap", 0, 1000, 1),
            range("chunk-loader.player-mode.mobs-per-chunk", 0, 16, 1),
            range("chunk-loader.player-mode.max-mobs", 0, 200, 1),
            label("xp-burner.enabled"),
            range("xp-burner.input-slots", 0, 54, 9),
            range("xp-burner.input-slots-per-level", 0, 54, 9),
            range("xp-burner.xp-per-cycle", 0.01, 1000000.0, 0.01),
            range("xp-burner.xp-per-cycle-per-level", 0.0, 1000000.0, 0.01),
            range("xp-burner.cycle-ticks", 1, 1200, 1),
            range("xp-burner.capacity", 10, 1000000, 10),
            range("xp-burner.capacity-per-level", 0, 1000000, 10),
            range("xp-burner.default-value", 0.0, 10.0, 0.01),
            label("xp-burner.play-particles"),
            label("mega-torch.enabled"),
            range("mega-torch.radius", 1, 128, 1),
            range("mega-torch.radius-per-level", 0, 32, 1),
            range("mega-torch.max-radius", 1, 128, 1),
            range("mega-torch.max-per-player", 0, 100, 1),
            label("mega-torch.needs-fuel"),
            range("mega-torch.xp-per-minute", 0.01, 10.0, 0.01),
            label("mega-torch.block-animals"));

    /** 2.51.0: chain lift, mob gripper and the float lift chain variant (config editor only; the settings page is full). */
    static final List<Entry> LIFT_ENTRIES = List.of(
            label("float-launcher.chain-variant"),
            label("item-lift.enabled"),
            range("item-lift.max-height", 1, 256, 1),
            range("item-lift.items-per-trip", 1, 64, 1),
            range("item-lift.items-per-level", 0, 64, 1),
            range("item-lift.trip-ticks", 1, 1200, 1),
            range("item-lift.ticks-per-block", 0, 100, 1),
            range("item-lift.max-per-player", 0, 1000, 1),
            label("item-lift.play-particles"),
            label("mob-gripper.enabled"),
            range("mob-gripper.radius", 1, 64, 1),
            range("mob-gripper.radius-per-level", 0, 16, 1),
            range("mob-gripper.max-radius", 1, 64, 1),
            range("mob-gripper.strength", 0.01, 2.0, 0.01),
            range("mob-gripper.strength-per-level", 0.0, 1.0, 0.01),
            range("mob-gripper.max-upward", 0.0, 1.0, 0.01),
            label("mob-gripper.pull-animals"),
            range("mob-gripper.max-per-player", 0, 100, 1),
            range("mob-gripper.player-distance", 0, 512, 1));

    /** Every labelled key of the config editor. */
    static List<Entry> all() {
        List<Entry> all = new java.util.ArrayList<>(ENTRIES);
        all.addAll(FUEL_ENTRIES);
        all.addAll(LIFT_ENTRIES);
        return all;
    }

    private BlockConfigEditor() {}

    private static Entry range(String path, double min, double max, double step) { return new Entry(path, min, max, step); }
    private static Entry label(String path) { return new Entry(path, Double.NaN, Double.NaN, Double.NaN); }

    static String labelKey(String path) { return "settings.option." + path.replace('.', '-') + ".label"; }
    static String descriptionKey(String path) { return "settings.option." + path.replace('.', '-') + ".description"; }

    /** {@code reload} is the same path as {@code /blockintegrations reload}: re-read config.yml, apply to all managers. */
    /**
     * Every switch in /vadmin features with its one-line description ({@code switches.<id>}); include-trapped-chests is
     * an option of the sorter, not a feature row.
     */
    static void declareSwitches(ConfigEditorInterface config, Plugin plugin, Lang lang) {
        for (Feature feature : Feature.values()) {
            // A null label would also drop the label set by register(): every switch gets its own name (2.44.1).
            config.feature(plugin, feature.path, lang.ref(feature.label()), lang.ref(feature.description()));
        }
        config.notFeature(plugin, "include-trapped-chests");
    }

    static void register(ConfigEditorInterface config, Plugin plugin, Lang lang, Runnable reload) {
        config.register(plugin, "config.yml", reload);
        for (String target : List.of("players", "pets")) {
            config.label(plugin, "guard-hives.target-" + target, lang.ref("switch-names.guard-" + target),
                    lang.ref("switches.guard-" + target));
        }
        for (Entry entry : all()) {
            config.label(plugin, entry.path(), lang.ref(labelKey(entry.path())), lang.ref(descriptionKey(entry.path())));
            if (entry.ranged()) config.range(plugin, entry.path(), entry.min(), entry.max(), entry.step());
        }
    }
}
