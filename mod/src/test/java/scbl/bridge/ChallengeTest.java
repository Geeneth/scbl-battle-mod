package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ChallengeTest {
    @Test
    void refusesWhenInBattleOrNoHealthyPokemon() {
        assertTrue(Challenge.refusal(true, 3).isPresent());
        assertTrue(Challenge.refusal(false, 0).isPresent());
        assertTrue(Challenge.refusal(true, 0).isPresent());
        assertTrue(Challenge.refusal(false, 1).isEmpty());
    }

    @Test
    void seatIsFourBlocksAheadAndFacesPlayer() {
        for (float yaw : new float[] {0f, 90f, 180f, -90f, 45f}) {
            double[] s = Challenge.seatSpot(10, 20, yaw);
            assertEquals(4.0, Math.hypot(s[0] - 10, s[1] - 20), 1e-9);
            // facing back at the player: its look direction points from the seat to the player
            float back = Challenge.yawFacing(s[0], s[1], 10, 20);
            double r = Math.toRadians(back);
            assertEquals(10, s[0] - Math.sin(r) * 4, 1e-6);
            assertEquals(20, s[1] + Math.cos(r) * 4, 1e-6);
        }
        double[] south = Challenge.seatSpot(0, 0, 0f);
        assertEquals(4.0, south[1], 1e-9); // yaw 0 looks toward +z
    }
}
