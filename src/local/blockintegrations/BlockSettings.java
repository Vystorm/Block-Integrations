package local.blockintegrations;

import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import org.bukkit.entity.Player;
import java.util.ArrayList;
import java.util.List;

/** Settings of {@link BlockIntegrations}: reading config.yml, the base values of each combination type, the server settings menu and the Core settings sections. Server thread only. */
final class BlockSettings {
    private final BlockIntegrations b;

    BlockSettings(BlockIntegrations b) { this.b = b; }

    void loadSettings() {
        b.switches = Feature.Switches.read(b.getConfig());
        b.sortRadius = boundedRadius(b.getConfig().getInt("radius", 10));
        b.cooldownTicks = Math.max(0L, b.getConfig().getLong("cooldown-ticks", 20L));
        b.includeTrappedChests = b.getConfig().getBoolean("include-trapped-chests", true);
        b.showNothingMessage = b.getConfig().getBoolean("messages.show-when-nothing-moved", false);

        b.vacuumRadius = boundedRadius(b.getConfig().getInt("vacuum.radius", 10));
        b.vacuumCooldownTicks = Math.max(0L, b.getConfig().getLong("vacuum.cooldown-ticks", 20L));
        b.harvestRadius = Math.max(1, Math.min(16, b.getConfig().getInt("combos.harvester.radius", 4)));
        b.harvestCooldownTicks = Math.max(20L, Math.min(12000L, b.getConfig().getLong("combos.harvester.cooldown-ticks", 200L)));
        b.harvestParticles = b.getConfig().getBoolean("combos.harvester.play-particles", true);
        b.harvestPauseWhenFull = b.getConfig().getBoolean("combos.harvester.pause-when-full", true);
        b.warpPadCooldownTicks = Math.max(0L, Math.min(12000L, b.getConfig().getLong("combos.warp-pad.cooldown-ticks", 100L)));
        b.xpCollectorRadius = Math.max(1, Math.min(16, b.getConfig().getInt("combos.xp-collector.radius", 6)));
        b.showVacuumNothingMessage = b.getConfig().getBoolean("vacuum.messages.show-when-nothing-moved", false);

        b.launchVelocity = boundedDouble(b.getConfig().getDouble("launcher.velocity", 1.70D), 0.1D, 4.0D);
        b.launchMinimumUpwardVelocity = boundedDouble(
                b.getConfig().getDouble("launcher.minimum-upward-velocity", 0.65D), 0.0D, 2.0D);
        b.launchCooldownTicks = Math.max(0L, b.getConfig().getLong("launcher.cooldown-ticks", 20L));
        b.launchSound = b.getConfig().getBoolean("launcher.play-sound", true);

        b.boosterVelocity = boundedDouble(b.getConfig().getDouble("booster.velocity", 1.15D), 0.1D, 3.0D);
        b.boosterCooldownTicks = Math.max(0L, b.getConfig().getLong("booster.cooldown-ticks", 10L));
        b.boosterSound = b.getConfig().getBoolean("booster.play-sound", false);
        b.protectBoosterIce = b.getConfig().getBoolean("booster.prevent-ice-melting", true);

        b.floatLaunchVelocity = boundedDouble(
                b.getConfig().getDouble("float-launcher.velocity", 1.25D), 0.1D, 4.0D);
        b.floatEffectDurationTicks = Math.max(1, Math.min(1200,
                b.getConfig().getInt("float-launcher.levitation-duration-ticks", 100)));
        b.floatEffectAmplifier = Math.max(0, Math.min(10,
                b.getConfig().getInt("float-launcher.levitation-amplifier", 0)));
        b.floatLaunchCooldownTicks = Math.max(0L,
                b.getConfig().getLong("float-launcher.cooldown-ticks", 60L));
        b.floatLaunchSound = b.getConfig().getBoolean("float-launcher.play-sound", true);
    }

    private int boundedRadius(int configured) {
        return Math.max(1, Math.min(32, configured));
    }

    private double boundedDouble(double configured, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, configured));
    }

    int comboBaseRange(ComboType type) {
        return switch (type) {
            case SORTER -> b.sortRadius;
            case VACUUM -> b.vacuumRadius;
            case HARVESTER -> b.harvestRadius;
            case XP_COLLECTOR -> b.xpCollectorRadius;
            default -> 1;
        };
    }

    double comboBasePower(ComboType type) {
        return switch (type) {
            case LAUNCHER -> b.launchVelocity;
            case BOOSTER -> b.boosterVelocity;
            case FLOAT_LAUNCHER -> b.floatLaunchVelocity;
            case HEAL -> 0.1D;
            default -> 0.1D;
        };
    }

    int comboBaseDuration(ComboType type) {
        return type == ComboType.FLOAT_LAUNCHER ? b.floatEffectDurationTicks : 1;
    }

    long comboBaseCooldown(ComboType type) {
        return switch (type) {
            case SORTER -> b.cooldownTicks;
            case VACUUM -> b.vacuumCooldownTicks;
            case LAUNCHER -> b.launchCooldownTicks;
            case BOOSTER -> b.boosterCooldownTicks;
            case FLOAT_LAUNCHER -> b.floatLaunchCooldownTicks;
            case HEAL -> 1L;
            case HARVESTER -> b.harvestCooldownTicks;
            case WARP_PAD -> b.warpPadCooldownTicks;
            case XP_COLLECTOR -> 1L;
            case CHUNK_LOADER, XP_BURNER, MEGA_TORCH, ITEM_LIFT, MOB_GRIPPER -> 1L;
        };
    }

    void openServerSettingsMenu(Player player) {
        List<DialogButton> buttons = new ArrayList<>();
        for (String section : BlockIntegrations.SETTINGS_SECTIONS) {
            String key = b.getName().toLowerCase(java.util.Locale.ROOT) + ":" + section;
            buttons.add(new DialogButton(b.lang.component(player, "settings.section." + section + ".title"),
                    b.lang.component(player, "settings.section." + section + ".description"), (p, r) -> {
                if (!b.core.settings().openSection(p, key)) b.lang.send(p, "general.settings-unavailable");
            }));
        }
        buttons.add(PortableMenuButtons.back(b.core, b::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(b.core));
        b.core.dialogs().open(b.host(), player, new DialogRequest(b.lang.component(player, "settings.dialog.title"),
                List.of(DialogBody.plainMessage(b.lang.component(player, "settings.dialog.body"))), List.of(),
                buttons, p -> p.isOnline() && p.hasPermission(BlockIntegrations.ADMIN_PERMISSION), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    void registerSettings() {
        java.util.function.Consumer<Player> reload = p -> b.reloadAll();
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .integer("radius", 1, 32, 1)
                .integer("cooldown-ticks", 0, 200, 5)
                .toggle("include-trapped-chests")
                .toggle("messages.show-when-nothing-moved")
                .integer("vacuum.radius", 1, 32, 1)
                .integer("vacuum.cooldown-ticks", 0, 200, 5)
                .toggle("vacuum.messages.show-when-nothing-moved")
                .integer("vacuum.automatic.interval-ticks", 20, 12000, 20)
                .integer("vacuum.automatic.max-per-player", 0, 100, 1)
                .integer("vacuum.automatic.player-distance", 0, 256, 8)
                .decimal("vacuum.automatic.max-millis-per-tick", 0.1, 20.0, 0.1)
                .decimal("launcher.velocity", 0.1, 4.0, 0.05)
                .decimal("launcher.minimum-upward-velocity", 0.0, 2.0, 0.05)
                .integer("launcher.cooldown-ticks", 0, 200, 5)
                .toggle("launcher.play-sound")
                .decimal("booster.velocity", 0.1, 3.0, 0.05)
                .integer("booster.cooldown-ticks", 0, 200, 5)
                .toggle("booster.play-sound")
                .toggle("booster.prevent-ice-melting")
                .decimal("float-launcher.velocity", 0.1, 4.0, 0.05)
                .integer("float-launcher.levitation-duration-ticks", 1, 1200, 10)
                .integer("float-launcher.levitation-amplifier", 0, 10, 1)
                .integer("float-launcher.cooldown-ticks", 0, 400, 5)
                .toggle("float-launcher.play-sound")
                .section(BlockIntegrations.SETTINGS_SECTIONS[0], reload));
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .toggle("combos.enabled")
                .integer("combos.upgrades.maximum-level", 1, 10, 1)
                .decimal("combos.scaling.cooldown-reduction-per-level", 0.0, 0.1, 0.005)
                .integer("combos.scaling.minimum-cooldown-ticks", 0, 100, 1)
                .decimal("combos.heal.amount", 0.1, 20.0, 0.1)
                .integer("combos.heal.aura-radius", 1, 32, 1)
                .integer("combos.heal.pulse-cooldown-ticks", 1, 1200, 5)
                .integer("combos.heal.damage-cooldown-ticks", 0, 1200, 10)
                .integer("combos.heal.minimum-distance", 1, 64, 1)
                .toggle("combos.heal.play-particles")
                .toggle("towers.play-sound")
                .toggle("combos.harvester.play-sound")
                .toggle("combos.xp-collector.play-sound")
                .toggle("combos.heal.play-sound")
                .integer("combos.harvester.storage-slots", 0, 54, 9)
                .toggle("combos.warp-pad.enabled")
                .integer("combos.warp-pad.base-distance", 8, 10000, 50)
                .integer("combos.warp-pad.distance-per-level", 0, 2000, 50)
                .integer("combos.warp-pad.cooldown-ticks", 0, 1200, 5)
                .integer("combos.warp-pad.max-per-player", 0, 100, 1)
                .toggle("combos.warp-pad.public.enabled")
                .integer("combos.warp-pad.public.max-per-player", -1, 100, 1)
                .toggle("combos.xp-collector.enabled")
                .integer("combos.xp-collector.radius", 1, 16, 1)
                .integer("combos.xp-collector.capacity", 10, 100000, 10)
                .integer("combos.xp-collector.capacity-per-level", 0, 100000, 10)
                .decimal("combos.xp-collector.player-safe-radius", 0.0, 16.0, 0.5)
                .section(BlockIntegrations.SETTINGS_SECTIONS[1], reload));
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .toggle("towers.enabled")
                .integer("towers.upgrades.maximum-level", 1, 10, 1)
                .integer("towers.max-per-player", 0, 100, 1)
                .integer("towers.attack-task-period-ticks", 1, 20, 1)
                .toggle("towers.pause-when-loot-full")
                .toggle("towers.experience.require-nearby-player")
                .decimal("towers.experience.player-radius", 8.0, 128.0, 1.0)
                .toggle("towers.experience.spawner-mobs")
                .toggle("towers.targeting.line-of-sight")
                .toggle("towers.targeting.ignore-named-mobs")
                .toggle("towers.loot.capture-nearby-plugin-drops")
                .toggle("towers.loot.drop-contents-when-broken")
                .section(BlockIntegrations.SETTINGS_SECTIONS[2], reload));
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .toggle("furnaces.enabled")
                .integer("furnaces.upgrades.maximum-level", 1, 10, 1)
                .decimal("furnaces.speed-multiplier-per-level", 0.0, 1.0, 0.01)
                .decimal("furnaces.fuel-efficiency-per-level", 0.0, 2.0, 0.01)
                .decimal("furnaces.bonus-yield-chance-per-level", 0.0, 1.0, 0.005)
                .decimal("furnaces.xp-boost-per-level", 0.0, 2.0, 0.05)
                .section(BlockIntegrations.SETTINGS_SECTIONS[3], reload));
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .toggle("traps.enabled")
                .toggle("traps.default-automatic")
                .integer("traps.default-cooldown-seconds", 10, 15, 5)
                .decimal("traps.throw-power", 0.5, 3.0, 0.1)
                .decimal("traps.sling-power", 0.5, 3.0, 0.1)
                .decimal("traps.sling-lift", 0.2, 2.0, 0.1)
                .decimal("traps.spike-damage", 0, 40, 0.5)
                .section(BlockIntegrations.SETTINGS_SECTIONS[4], reload));
        b.core.settings().register(b.host(), b.new LocalizedSettings()
                .toggle("anvils.enabled")
                .integer("anvils.base-xp-cost", 1, 100000, 1)
                .integer("anvils.unbreakable-xp-cost", 1, 1000000, 1)
                .section(BlockIntegrations.SETTINGS_SECTIONS[5], reload));
        registerFuelMachineSettings(reload);
    }

    /** 2.51.0: chunk loader, XP burner and mega torch in their own settings section (the value tables stay in config.yml). */
    private void registerFuelMachineSettings(java.util.function.Consumer<Player> reload) {
        BlockIntegrations.LocalizedSettings settings = b.new LocalizedSettings();
        for (BlockConfigEditor.Entry entry : BlockConfigEditor.FUEL_ENTRIES) {
            if (!entry.ranged()) settings.toggle(entry.path());
            else if (entry.step() == Math.rint(entry.step()) && entry.min() == Math.rint(entry.min()))
                settings.integer(entry.path(), (int) entry.min(), (int) entry.max(), (int) entry.step());
            else settings.decimal(entry.path(), entry.min(), entry.max(), entry.step());
        }
        b.core.settings().register(b.host(), settings.section(BlockIntegrations.SETTINGS_SECTIONS[6], reload));
    }
}
