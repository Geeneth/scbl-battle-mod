package scbl.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ChoicesTest {
    @Test
    void publicLogHidesOpponentExactHp() {
        List<String> in = List.of(
                "|split|p2", "|-damage|p2a: X|188/222", "|-damage|p2a: X|85/100",
                "|split|p1", "|-damage|p1a: Y|30/145", "|-damage|p1a: Y|21/100");
        assertEquals(
                List.of("|-damage|p2a: X|85/100", "|-damage|p1a: Y|30/145", "|-damage|p1a: Y|21/100"),
                Choices.publicLog(in, "p1"));
    }

    @Test
    void publicLogDropsRequestTimeAndEmptyLines() {
        List<String> in = List.of("", "|request|{\"side\":{}}", "|t:|1700000000", "|turn|1");
        assertEquals(List.of("|turn|1"), Choices.publicLog(in, "p1"));
    }

    @Test
    void rewriteIds() {
        Map<String, String> names = Map.of("7360f79c-4297-497b-9495-f994ff6f616e", "Pikachu");
        assertEquals("|switch|p2a: Pikachu|Pikachu",
                Choices.rewriteIds("|switch|p2a: 7360f79c-4297-497b-9495-f994ff6f616e|Pikachu", names));
    }

    @Test
    void parse() {
        assertEquals(Optional.of(new Choices.Choice("move", 2)), Choices.parse("move 2"));
        assertEquals(Optional.of(new Choices.Choice("switch", 1)), Choices.parse("switch 1"));
        for (String bad : new String[] {"move 0", "switch 0", "move -1", "tera", "move 1 terastallize",
                "move 2 ", " move 2", "move  2", "Move 2", "move", ""}) {
            assertTrue(Choices.parse(bad).isEmpty(), bad);
        }
        assertTrue(Choices.parse(null).isEmpty());
    }
}
