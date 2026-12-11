package scbl.bridge;

/** Plain-value facing checks and log lines (MOD-55), free of Minecraft types so they can be unit tested. */
final class Facing {
    /** A drift of more than this many degrees is re-applied; a smaller one is left alone. */
    static final float TOLERANCE_DEGREES = 3f;
    /** The hold checks the NPCs this often (1 s). */
    static final int HOLD_TICKS = 20;

    private Facing() {}

    /** Shortest signed angle from a to b, in (-180, 180]. */
    static float delta(float a, float b) {
        float d = (b - a) % 360f;
        if (d <= -180f) d += 360f;
        if (d > 180f) d -= 360f;
        return d;
    }

    /** True when any of the actual angles is more than the tolerance away from the wanted yaw. */
    static boolean drifted(float wanted, float yaw, float head, float body) {
        return Math.abs(delta(wanted, yaw)) > TOLERANCE_DEGREES
                || Math.abs(delta(wanted, head)) > TOLERANCE_DEGREES
                || Math.abs(delta(wanted, body)) > TOLERANCE_DEGREES;
    }

    /** True on the ticks at which the hold looks at the NPCs. */
    static boolean holdDue(long tick) {
        return tick > 0 && tick % HOLD_TICKS == 0;
    }

    /** The log line; the drifted marker names the yaw that was wanted. */
    static String line(String id, int seat, float wanted, float yaw, float head, float body) {
        String s = "[scbl] " + id + " facing seat=" + seat + " yaw=" + yaw + " head=" + head + " body=" + body;
        return drifted(wanted, yaw, head, body) ? s + " drifted wanted=" + wanted : s;
    }
}
