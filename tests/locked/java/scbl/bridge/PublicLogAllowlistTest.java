package scbl.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Pins invariant 1 (MOD-29): unrevealed opponent Pokémon and moves never reach the model. */
class PublicLogAllowlistTest {
    private static final List<String> RAW = List.of(
            "|player|p1|Alice|1",
            "|teamsize|p2|3",
            "|pp_update|p1: Pikachu|Thunderbolt: 24/24",
            "|pp_update|p2: Pikachu|Surf: 24/24",
            "|pp_update|p2: Gengar|Shadow Ball: 24/24",
            "|pp_update|p2: Snorlax|Body Slam: 24/24",
            "|poke|p2|Gengar, L50|",
            "|error|[Invalid choice] Gengar",
            "|switch|p2a: Pikachu|Pikachu, L50|100/100",
            "|move|p2a: Pikachu|Surf|p1a: Pikachu",
            "|-damage|p1a: Pikachu|50/100",
            "|turn|1");

    @Test
    void opponentPpUpdateLinesAreDropped() {
        List<String> out = Choices.publicLog(RAW, "p1");
        assertFalse(out.stream().anyMatch(l -> l.startsWith("|pp_update|p2")), out.toString());
        assertEquals(true, out.contains("|pp_update|p1: Pikachu|Thunderbolt: 24/24"), out.toString());
    }

    @Test
    void unrevealedOpponentNamesAndMovesNeverAppear() {
        List<String> out = Choices.publicLog(RAW, "p1");
        for (String l : out) {
            assertFalse(l.contains("Gengar") || l.contains("Snorlax"), l);
            assertFalse(l.contains("Shadow Ball") || l.contains("Body Slam"), l);
            assertFalse(l.startsWith("|error|") || l.startsWith("|poke|"), l);
        }
        assertEquals(true, out.contains("|switch|p2a: Pikachu|Pikachu, L50|100/100"));
        assertEquals(true, out.contains("|turn|1"));
    }

    @Test
    void symmetricForSeatTwo() {
        List<String> out = Choices.publicLog(RAW, "p2");
        assertFalse(out.stream().anyMatch(l -> l.startsWith("|pp_update|p1")), out.toString());
        assertEquals(true, out.contains("|pp_update|p2: Gengar|Shadow Ball: 24/24"), out.toString());
    }
}
