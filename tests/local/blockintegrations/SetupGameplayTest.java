package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;

import Vystorm.vystorm_core._uiMethods.settings.SetupDefinition;
import Vystorm.vystorm_core._uiMethods.settings.SetupDefinition.Target;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** BlockIntegrations's setup.yml gameplay section (Core 0.84.0): parsed by Core against the shipped config.yml. */
class SetupGameplayTest {
    private static final List<String> SWITCHES = List.of(
            "launcher.enabled",
            "booster.enabled",
            "float-launcher.enabled",
            "combos.warp-pad.enabled",
            "combos.warp-pad.public.enabled",
            "item-lift.enabled",
            "sorter.enabled",
            "sort-locks.enabled",
            "vacuum.enabled",
            "vacuum.automatic.enabled",
            "combos.harvester.enabled",
            "planters.enabled",
            "combos.xp-collector.enabled",
            "xp-burner.enabled",
            "mob-gripper.enabled",
            "portable-spawners.enabled",
            "towers.enabled",
            "traps.enabled",
            "guard-hives.enabled",
            "guard-hives.survive-sting",
            "combos.heal.enabled",
            "mega-torch.enabled",
            "furnaces.enabled",
            "anvils.enabled",
            "enchanting-tables.enabled",
            "enchanting-tables.extra-levels",
            "workstations.brewing-stands",
            "workstations.campfires",
            "combos.enabled",
            "machine-blueprints.enabled",
            "chunk-loader.enabled",
            "chunk-loader.player-mode.enabled",
            "grenades.enabled",
            "grenades.fill.enabled",
            "grenades.dig.enabled",
            "grenades.growth.enabled",
            "grenades.seeds.enabled",
            "grenades.light.enabled");
    private static final List<String> INERT_SWITCHES = List.of("blocks.enabled");
    private static final List<String> GROUPS = List.of("transport",
            "storage",
            "farming",
            "defence",
            "workstations",
            "upgrades",
            "chunk-loaders",
            "grenades");
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");

    private static SetupDefinition setup() throws SetupDefinition.Invalid {
        return SetupDefinition.fromResources(Path.of("."));
    }

    @Test
    void wholeSetupIsAcceptedByCore() throws Exception {
        SetupDefinition setup = setup();
        assertTrue(setup.gameplay().declared());
        assertFalse(setup.questions().isEmpty(), "the existing questions stay");
    }

    @Test
    void everyGameplaySwitchIsDeclared() throws Exception {
        var gameplay = setup().gameplay();
        for (String path : SWITCHES)
            assertTrue(gameplay.switches().contains(new Target("config.yml", path)), path);
        assertEquals(SWITCHES.size(), gameplay.switches().size(), "no switch beyond the list");
        for (String path : INERT_SWITCHES)
            assertEquals(false, gameplay.inert().get(new Target("config.yml", path)), path);
    }

    @Test
    void freshInstallHasEverythingOff() throws Exception {
        var gameplay = setup().gameplay();
        var inert = gameplay.inertValues();
        for (Target t : gameplay.switches()) assertEquals(false, inert.get(t), t.toString());
        for (String path : INERT_SWITCHES) assertEquals(false, inert.get(new Target("config.yml", path)), path);
        assertEquals(SWITCHES.size() + INERT_SWITCHES.size(), inert.size());
    }

    @Test
    void anyGroupOnRestoresTheMasterSwitch() throws Exception {
        var gameplay = setup().gameplay();
        for (String id : GROUPS) {
            var values = gameplay.values(Set.of(id), t -> Boolean.TRUE);
            for (String path : INERT_SWITCHES) assertEquals(true, values.get(new Target("config.yml", path)), id + " " + path);
            for (Target t : gameplay.group(id).switches()) assertEquals(true, values.get(t), id + " " + t);
        }
    }

    @Test
    void groupsPresetsAndTexts() throws Exception {
        var gameplay = setup().gameplay();
        assertEquals(GROUPS, gameplay.groups().stream().map(SetupDefinition.Group::id).toList());
        for (var group : gameplay.groups()) {
            for (String lang : LANGUAGES) {
                assertFalse(group.label().getOrDefault(lang, "").isBlank(), group.id() + " label " + lang);
                assertFalse(group.description().getOrDefault(lang, "").isBlank(), group.id() + " description " + lang);
            }
        }
        assertFalse(gameplay.presets().isEmpty());
        for (var preset : gameplay.presets()) {
            for (String lang : LANGUAGES) assertFalse(preset.label().getOrDefault(lang, "").isBlank(), preset.id() + " " + lang);
            for (String id : preset.groups()) assertNotNull(gameplay.group(id), preset.id() + " -> " + id);
            assertNotNull(gameplay.groupsOf(preset.id()));
        }
        assertTrue(gameplay.groups().stream().anyMatch(SetupDefinition.Group::recommended));
    }
}
