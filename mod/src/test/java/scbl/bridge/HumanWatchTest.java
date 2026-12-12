package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** MOD-52: the per-tick human watch (log lines once per turn, slow human vs frozen match). */
class HumanWatchTest {
    private final Object r1 = new Object();
    private final Object r2 = new Object();

    @Test
    void waitingLineOncePerTurnThenAnsweredLineOnce() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        for (int t = 0; t < 50; t++) assertFalse(w.update(t, r1, false, false, true, 0, "m1", 1, out));
        assertEquals(List.of("[scbl] m1 waiting for human turn 1"), out);
        out.clear();
        for (int t = 50; t < 60; t++) w.update(t, r1, false, true, true, 0, "m1", 1, out);
        // MOD-59: the new "choice seen" line now comes with the answer
        assertEquals(List.of("[scbl] m1 human choice seen turn=1", "[scbl] m1 human answered turn 1"), out);
        out.clear();
        w.update(60, r2, false, false, true, 60, "m1", 2, out); // next turn: waiting again, once
        w.update(61, r2, false, false, true, 60, "m1", 2, out);
        assertEquals(List.of("[scbl] m1 waiting for human turn 2"), out);
    }

    @Test
    void answerSeenOnlyAsDispatchIsStillLogged() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(1, r1, false, false, true, 0, "m1", 1, out);
        out.clear();
        w.update(2, null, false, false, true, 0, "m1", 1, out); // Cobblemon dispatched and nulled the request
        assertEquals(List.of("[scbl] m1 human answered turn 1"), out);
    }

    @Test
    void slowHumanIsNeverEnded() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        for (long t = 0; t < 5L * Stall.HUMAN_STALL_TICKS; t += 100)
            assertFalse(w.update(t, r1, false, false, true, 0, "m1", 1, out));
    }

    @Test
    void frozenMatchEndsAfterTenMinutesEvenIfCobblemonWipesTheHumanResponses() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(0, r1, false, true, true, 0, "m1", 1, out); // human answered, NPC applied
        // later the responses are gone (wiped) but the request never changed: still counts as answered
        assertFalse(w.update(Stall.HUMAN_STALL_TICKS, r1, false, false, true, 0, "m1", 1, out));
        assertTrue(w.update(Stall.HUMAN_STALL_TICKS + 1, r1, false, false, true, 0, "m1", 1, out));
        assertTrue(w.answered());
    }

    @Test
    void newRequestRestartsTheClock() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(0, r1, false, true, true, 0, "m1", 1, out);
        long t = Stall.HUMAN_STALL_TICKS - 5;
        w.update(t, r2, false, true, true, t, "m1", 2, out);
        assertFalse(w.update(t + 100, r2, false, true, true, t, "m1", 2, out));
    }

    @Test
    void npcFallbackIsHeldWhileHumanThinks() {
        // old behaviour: no hold at all, so the 15 s stall fallback re-answered the NPC at random while the player thought
        assertTrue(HumanWatch.holdNpcFallback(true, false));
        assertFalse(HumanWatch.holdNpcFallback(true, true));
        assertFalse(HumanWatch.holdNpcFallback(false, false)); // model-vs-model is unchanged
    }

    @Test
    void openingRequestSwapIsNotAnAnswer() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(1, r1, false, false, true, 0, "m1", 0, out);
        w.update(30, r2, false, false, true, 0, "m1", 0, out); // Cobblemon replaced the opening request
        w.update(60, r2, false, false, true, 0, "m1", 0, out);
        assertFalse(w.answered());
        assertFalse(out.stream().anyMatch(l -> l.contains("answered") || l.contains("choice seen")));
    }

    @Test
    void realResponsesLogChoiceSeenAndAnsweredExactlyOnce() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(1, r1, false, false, true, 0, "m1", 0, out);
        w.update(30, r2, false, false, true, 0, "m1", 0, out);
        out.clear();
        for (int t = 40; t < 50; t++) w.update(t, r2, false, true, true, 0, "m1", 0, out);
        w.update(60, null, false, false, true, 0, "m1", 0, out); // dispatched afterwards: no second line
        assertEquals(List.of("[scbl] m1 human choice seen turn=0", "[scbl] m1 human answered turn 0"), out);
    }

    @Test
    void nullOrWaitWithoutEarlierChooseRequestIsNotAnAnswer() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(1, null, false, false, true, 0, "m1", 0, out);
        w.update(2, r1, true, false, true, 0, "m1", 0, out);
        assertFalse(w.answered());
        assertFalse(out.stream().anyMatch(l -> l.contains("answered")));
    }

    @Test
    void chooseTurningIntoWaitCountsAsAnswered() {
        HumanWatch w = new HumanWatch();
        List<String> out = new ArrayList<>();
        w.update(1, r1, false, false, true, 0, "m1", 1, out);
        out.clear();
        w.update(2, r2, true, false, true, 0, "m1", 1, out);
        assertEquals(List.of("[scbl] m1 human answered turn 1"), out);
        assertTrue(w.answered());
    }
}
