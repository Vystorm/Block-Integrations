package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PendingSkillXpTest {
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void givenAnOwnerAndDiscipline_whenKey_thenOwnerColonDiscipline() {
        assertEquals(OWNER + ":smelting", PendingSkillXp.key(OWNER, "smelting"));
    }

    @Test
    void givenEntriesOfTwoOwners_whenTotal_thenOnlyFinitePositiveEntriesOfTheOwnerCount() {
        Map<String, Double> pending = Map.of(PendingSkillXp.key(OWNER, "a"), 2.5D, PendingSkillXp.key(OWNER, "b"), -1.0D,
                PendingSkillXp.key(OWNER, "c"), Double.NaN, PendingSkillXp.key(OTHER, "a"), 7.0D);
        assertEquals(2.5D, PendingSkillXp.total(pending, OWNER));
    }

    @Test
    void givenHugeValues_whenTotal_thenItStopsAtTheLargestDouble() {
        Map<String, Double> pending = Map.of(PendingSkillXp.key(OWNER, "a"), Double.MAX_VALUE, PendingSkillXp.key(OWNER, "b"), Double.MAX_VALUE);
        assertEquals(Double.MAX_VALUE, PendingSkillXp.total(pending, OWNER));
    }
}
