package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** MOD-58: the NPC class choice. Plain values only, so no Cobblemon is needed. */
class NpcClassChoiceTest {
    @Test
    void foundClassIsUsedAndNothingLogged() {
        List<String> logs = new ArrayList<>();
        String got = NpcClassChoice.choose("standard", () -> { throw new AssertionError("fallback used"); }, logs::add);
        assertEquals("standard", got);
        assertTrue(logs.isEmpty());
    }

    @Test
    void nullFallsBackAndLogsTheLine() {
        List<String> logs = new ArrayList<>();
        String got = NpcClassChoice.choose(null, () -> "random-one", logs::add);
        assertEquals("random-one", got);
        assertEquals(List.of("[scbl] NPC class cobblemon:standard not found, using random"), logs);
    }

    @Test
    void spawnLineFormat() {
        assertEquals("[scbl] m1 seat=1 npc class=cobblemon:standard", NpcClassChoice.spawnLine("m1", 1, "cobblemon:standard"));
    }

    @Test
    void helperUsesNoCobblemonTypes() {
        for (var m : NpcClassChoice.class.getDeclaredMethods())
            assertFalse(m.toGenericString().contains("cobblemon."), m.toGenericString());
    }
}
