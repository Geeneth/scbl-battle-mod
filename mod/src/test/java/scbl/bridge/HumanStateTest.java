package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** MOD-59: exact text and pacing of the state line. */
class HumanStateTest {
    private static String v(int responses, boolean mustChoose) {
        return HumanState.values(2, "choose", mustChoose, responses, "wait", false, true);
    }

    @Test
    void exactText() {
        assertEquals("[scbl] m1 state turn=2 human(req=choose mustChoose=true responses=0) npc(req=wait mustChoose=false"
                + " applied=true) quiet=7", HumanState.line("m1", v(0, true), 7));
        assertEquals("none", HumanState.reqKind(false, false));
        assertEquals("wait", HumanState.reqKind(true, true));
        assertEquals("choose", HumanState.reqKind(true, false));
    }

    @Test
    void changesLogAtMostOncePerSecond() {
        HumanState s = new HumanState();
        List<String> out = new ArrayList<>();
        s.update(0, 0, "m1", v(0, true), out);
        s.update(5, 0, "m1", v(1, true), out); // changed but too soon
        assertEquals(1, out.size());
        s.update(20, 0, "m1", v(1, true), out); // the pending change is logged once a second has passed
        assertEquals(2, out.size());
        assertTrue(out.get(1).contains("responses=1"));
        s.update(21, 0, "m1", v(1, true), out); // no change, not quiet long enough
        assertEquals(2, out.size());
    }

    @Test
    void whileStuckLogsEveryTenSecondsFromTwentySeconds() {
        HumanState s = new HumanState();
        List<String> out = new ArrayList<>();
        s.update(0, 0, "m1", v(0, true), out);
        for (long t = 1; t < 400; t++) s.update(t, 0, "m1", v(0, true), out);
        assertEquals(1, out.size()); // quiet < 20 s
        s.update(400, 0, "m1", v(0, true), out);
        assertEquals(2, out.size());
        assertTrue(out.get(1).endsWith("quiet=20"));
        for (long t = 401; t < 600; t++) s.update(t, 0, "m1", v(0, true), out);
        assertEquals(2, out.size());
        s.update(600, 0, "m1", v(0, true), out);
        assertEquals(3, out.size());
        assertTrue(out.get(2).endsWith("quiet=30"));
    }
}
