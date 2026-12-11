package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class FacingTest {
    @Test
    void smallDriftIsNotDetected() {
        assertFalse(Facing.drifted(90f, 91f, 89f, 92f));
        assertFalse(Facing.drifted(90f, 90f, 90f, 90f));
    }

    @Test
    void largeDriftInAnyAngleIsDetected() {
        assertTrue(Facing.drifted(90f, 120f, 90f, 90f));
        assertTrue(Facing.drifted(90f, 90f, 0f, 90f));
        assertTrue(Facing.drifted(90f, 90f, 90f, -90f));
    }

    @Test
    void wrapAroundIsNotDrift() {
        assertFalse(Facing.drifted(179f, -179f, 180f, -180f));
        assertEquals(2f, Facing.delta(179f, -179f), 1e-4);
        assertTrue(Facing.drifted(179f, 150f, 179f, 179f));
    }

    @Test
    void holdChecksEveryTwentyTicks() {
        assertFalse(Facing.holdDue(0));
        assertFalse(Facing.holdDue(19));
        assertTrue(Facing.holdDue(20));
        assertTrue(Facing.holdDue(40));
    }

    @Test
    void lineMarksDrift() {
        assertEquals("[scbl] m1 facing seat=0 yaw=90.0 head=90.0 body=90.0", Facing.line("m1", 0, 90f, 90f, 90f, 90f));
        String d = Facing.line("m1", 1, 90f, 10f, 90f, 90f);
        assertTrue(d.startsWith("[scbl] m1 facing seat=1 yaw=10.0 head=90.0 body=90.0"));
        assertTrue(d.contains("drifted"));
    }
}
