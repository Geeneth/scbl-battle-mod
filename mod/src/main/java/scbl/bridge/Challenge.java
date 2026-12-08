package scbl.bridge;

import java.util.Optional;

/** Pure helpers (no Minecraft types) for /scbl challenge. */
public final class Challenge {
    private Challenge() {}

    public static final double SEAT_DISTANCE = 4.0;

    /** Why a player may not challenge right now, or empty if they may. */
    public static Optional<String> refusal(boolean inBattle, int healthyPartyCount) {
        if (inBattle) return Optional.of("you are already in a battle");
        if (healthyPartyCount <= 0) return Optional.of("you have no healthy Pokémon in your party");
        return Optional.empty();
    }

    /** {x, z} of the spot 4 blocks ahead of a player at (x, z) looking along yawDegrees (Minecraft yaw: 0 = +z, 90 = -x). */
    public static double[] seatSpot(double x, double z, float yawDegrees) {
        double r = Math.toRadians(yawDegrees);
        return new double[] {x - Math.sin(r) * SEAT_DISTANCE, z + Math.cos(r) * SEAT_DISTANCE};
    }

    /** Yaw that makes something at the seat spot face the player standing at (px, pz). */
    public static float yawFacing(double fromX, double fromZ, double px, double pz) {
        return (float) Math.toDegrees(Math.atan2(-(px - fromX), pz - fromZ));
    }
}
