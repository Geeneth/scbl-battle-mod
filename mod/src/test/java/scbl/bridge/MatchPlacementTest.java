package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MatchPlacementTest {
    private static void check(Challenge.SeatPlacement p, double px, double pz) {
        assertEquals(3.0, Math.hypot(p.ax() - px, p.az() - pz), 1e-9);
        assertEquals(3.0, Math.hypot(p.bx() - px, p.bz() - pz), 1e-9);
        assertEquals(6.0, Math.hypot(p.ax() - p.bx(), p.az() - p.bz()), 1e-9);
        // look 6 blocks along each yaw: lands on the other seat
        double ra = Math.toRadians(p.ayaw());
        assertEquals(p.bx(), p.ax() - Math.sin(ra) * 6, 1e-6);
        assertEquals(p.bz(), p.az() + Math.cos(ra) * 6, 1e-6);
        double rb = Math.toRadians(p.byaw());
        assertEquals(p.ax(), p.bx() - Math.sin(rb) * 6, 1e-6);
        assertEquals(p.az(), p.bz() + Math.cos(rb) * 6, 1e-6);
    }

    @Test
    void fourDirections() {
        // Minecraft yaw: 0 = +z (south), 90 = -x (west), 180 = -z (north), -90 = +x (east)
        var south = Challenge.playerMatch(10, 20, 0f);
        assertEquals(10, south.ax(), 1e-9); assertEquals(23, south.az(), 1e-9);
        assertEquals(10, south.bx(), 1e-9); assertEquals(17, south.bz(), 1e-9);
        var north = Challenge.playerMatch(10, 20, 180f);
        assertEquals(17, north.az(), 1e-9);
        assertEquals(23, north.bz(), 1e-9);
        var west = Challenge.playerMatch(10, 20, 90f);
        assertEquals(7, west.ax(), 1e-9); assertEquals(20, west.az(), 1e-9);
        assertEquals(13, west.bx(), 1e-9);
        var east = Challenge.playerMatch(10, 20, -90f);
        assertEquals(13, east.ax(), 1e-9); assertEquals(7, east.bx(), 1e-9);
        for (var p : new Challenge.SeatPlacement[] {south, north, west, east}) check(p, 10, 20);
    }

    @Test
    void seatAFacesThePlayerAndSeatBTheirBack() {
        var p = Challenge.playerMatch(0, 0, 0f);
        assertEquals(180f, Math.abs(p.ayaw()), 1e-4); // A at +z looks toward -z
        assertEquals(0f, p.byaw(), 1e-4);             // B at -z looks toward +z
    }

    @Test
    void nonAxisAngle() {
        for (float yaw : new float[] {37f, -123.5f, 200f}) check(Challenge.playerMatch(-5.5, 8.25, yaw), -5.5, 8.25);
    }

    @Test
    void consoleKeepsOldPositionsAndFacesEachOther() {
        var p = Challenge.consoleMatch(100.5, -40.5);
        assertEquals(100.5, p.ax(), 1e-9); assertEquals(-40.5, p.az(), 1e-9);
        assertEquals(106.5, p.bx(), 1e-9); assertEquals(-40.5, p.bz(), 1e-9);
        assertEquals(6.0, Math.hypot(p.ax() - p.bx(), p.az() - p.bz()), 1e-9);
        double ra = Math.toRadians(p.ayaw());
        assertEquals(p.bx(), p.ax() - Math.sin(ra) * 6, 1e-6);
        double rb = Math.toRadians(p.byaw());
        assertEquals(p.ax(), p.bx() - Math.sin(rb) * 6, 1e-6);
    }
}
