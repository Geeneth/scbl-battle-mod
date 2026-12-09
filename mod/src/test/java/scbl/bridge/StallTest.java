package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class StallTest {
    /** MOD-30: the other seat thinks for 40 s, then both are applied; the fast seat must not be redone at once. */
    @Test
    void slowOtherSeatDoesNotTriggerFallback() {
        long fastApplied = 10;
        long slowApplied = 10 + 20 * 40;
        assertFalse(Stall.stalled(slowApplied + 1, fastApplied, slowApplied));
        assertFalse(Stall.stalled(slowApplied + Stall.TICKS, fastApplied, slowApplied));
    }

    @Test
    void realRejectionStillFallsBackAfterBothAnswered() {
        long slowApplied = 800;
        assertTrue(Stall.stalled(slowApplied + Stall.TICKS + 1, 10, slowApplied));
    }

    @Test
    void singleSeatRequestUsesOwnClock() {
        assertFalse(Stall.stalled(10 + Stall.TICKS, 10, -1));
        assertTrue(Stall.stalled(10 + Stall.TICKS + 1, 10, -1));
    }

    @Test
    void unansweredSeatNeverStalls() {
        assertFalse(Stall.stalled(100000, -1, 5));
    }

    /** MOD-41: the third rejected fallback is allowed, the next stall for the same request ends the match. */
    @Test
    void capEndsMatchAfterThreeFallbacks() {
        assertFalse(Stall.exhausted(0));
        assertFalse(Stall.exhausted(Stall.MAX_FALLBACKS - 1));
        assertTrue(Stall.exhausted(Stall.MAX_FALLBACKS));
        assertEquals(3, Stall.MAX_FALLBACKS);
    }

    @Test
    void stuckThresholdFollowsTheDeadline() {
        assertEquals(20 * 315, Stall.stuckTicks(180000)); // 180 + 15 + 120 s
        assertEquals(20 * 225, Stall.stuckTicks(90000));
        assertFalse(Stall.stuck(20 * 315, 0, 180000));
        assertTrue(Stall.stuck(20 * 315 + 1, 0, 180000));
        assertTrue(Stall.stuck(20 * 315 + 1, 0, 90000));
        assertFalse(Stall.stuck(20 * 315 + 1, 100, 180000));
    }

    @Test
    void matchLimitIs60MinutesForModelsAnd30WithAPlayer() {
        assertEquals(20 * 60 * 60, Stall.maxTicks(false));
        assertEquals(20 * 60 * 30, Stall.maxTicks(true));
    }

    /** MOD-41: the fast seat answered, then Cobblemon's turn() set mustChoose again and cleared the answer. */
    @Test
    void answerClearedByCobblemonIsDetected() {
        assertTrue(Stall.answerWiped(true, true, false));
        assertFalse(Stall.answerWiped(true, false, false)); // answer still pending, as normal
        assertFalse(Stall.answerWiped(false, true, false)); // not answered yet: the brain is still thinking
        assertFalse(Stall.answerWiped(true, true, true));   // a wait request is never answered
    }
}
