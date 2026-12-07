package scbl.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Pins invariant 1: what the mod sends to /decide never carries the opponent's exact HP or side-private lines. */
class PublicLogInvariantTest {
    private static final List<String> RAW = List.of(
            "|t:|1700000000",
            "|request|{\"side\":{\"id\":\"p1\"}}",
            "|split|p2",
            "|-damage|p2a: Garchomp|188/222",
            "|-damage|p2a: Garchomp|85/100",
            "|split|p1",
            "|-damage|p1a: Pikachu|30/145",
            "|-damage|p1a: Pikachu|21/100",
            "|turn|2");

    @Test
    void opponentExactHpNeverReachesTheOutputOnlyThePercentageDoes() {
        List<String> out = Choices.publicLog(RAW, "p1");
        assertFalse(out.stream().anyMatch(l -> l.contains("188/222")), out.toString());
        assertEquals(true, out.contains("|-damage|p2a: Garchomp|85/100"), out.toString());
    }

    @Test
    void bothSeatsViewsHideTheOtherSidesExactHp() {
        List<String> asP2 = Choices.publicLog(RAW, "p2");
        assertFalse(asP2.stream().anyMatch(l -> l.contains("30/145")), asP2.toString());
        assertEquals(true, asP2.contains("|-damage|p1a: Pikachu|21/100"), asP2.toString());
        assertEquals(true, asP2.contains("|-damage|p2a: Garchomp|188/222"), asP2.toString());
    }

    @Test
    void ownSeatKeepsExactHp() {
        List<String> out = Choices.publicLog(RAW, "p1");
        assertEquals(true, out.contains("|-damage|p1a: Pikachu|30/145"), out.toString());
    }

    @Test
    void splitMarkersAndPrivateEnvelopeLinesAreDropped() {
        for (String seat : new String[] {"p1", "p2"}) {
            List<String> out = Choices.publicLog(RAW, seat);
            for (String l : out) {
                assertFalse(l.startsWith("|split|"), l);
                assertFalse(l.startsWith("|request|"), l);
                assertFalse(l.startsWith("|t:|"), l);
                assertFalse(l.isEmpty());
            }
            assertEquals(true, out.contains("|turn|2"));
        }
    }
}
