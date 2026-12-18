package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** MOD-52: logging text and the stall guard for matches with a player. */
class HumanStallTest {
    @Test
    void logLinesHaveExactText() {
        assertEquals("[scbl] m1 human answered turn 3", Stall.humanAnsweredLine("m1", 3));
        assertEquals("[scbl] m1 human choice seen turn=3", Stall.humanChoiceSeenLine("m1", 3));
        assertEquals("[scbl] m1 waiting for human turn 3", Stall.waitingForHumanLine("m1", 3));
        assertEquals("[scbl] m1 p1 answer applied turn 3", Stall.npcAppliedLine("m1", "p1", 3));
    }

    @Test
    void slowHumanIsNeverStalled() {
        assertTrue(Stall.waitingForHuman(true, false));
        assertFalse(Stall.humanStalled(1_000_000, true, false, 0)); // NPC applied, human still thinking, hours later
        assertFalse(Stall.waitingForHuman(false, false));
        assertFalse(Stall.waitingForHuman(true, true));
    }

    @Test
    void bothAnsweredButNoProgressEndsAfterTenMinutes() {
        assertEquals(12_000, Stall.HUMAN_STALL_TICKS);
        assertFalse(Stall.humanStalled(100 + Stall.HUMAN_STALL_TICKS, true, true, 100));
        assertTrue(Stall.humanStalled(100 + Stall.HUMAN_STALL_TICKS + 1, true, true, 100));
    }

    @Test
    void notStalledUntilNpcAnswerApplied() {
        assertFalse(Stall.humanStalled(1_000_000, false, true, 0));
    }
}
