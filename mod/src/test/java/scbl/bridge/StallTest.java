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
}
