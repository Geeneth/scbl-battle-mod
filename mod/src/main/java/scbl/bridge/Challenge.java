package scbl.bridge;

import java.util.Optional;

/** Pure helpers (no Minecraft types) for /scbl challenge. */
public final class Challenge {
    private Challenge() {}

    public static final double SEAT_DISTANCE = 4.0;
    /** Distance from the player to each seat in a model-vs-model match the player starts. */
    public static final double MATCH_SEAT_DISTANCE = 3.0;
    /** Distance between the two seats of a console match. */
    public static final double CONSOLE_SEAT_GAP = 6.0;

    /** Where the two seats of a match stand and which way they face (Minecraft yaw). */
    public record SeatPlacement(double ax, double az, float ayaw, double bx, double bz, float byaw) {}

    /** Why a player may not challenge right now, or empty if they may. */
    public static Optional<String> refusal(boolean inBattle, int healthyPartyCount) {
        if (inBattle) return Optional.of("you are already in a battle");
        if (healthyPartyCount <= 0) return Optional.of("you have no healthy Pokémon in your party");
        return Optional.empty();
    }

    /** {x, z} of the spot 4 blocks ahead of a player at (x, z) looking along yawDegrees (Minecraft yaw: 0 = +z, 90 = -x). */
    public static double[] seatSpot(double x, double z, float yawDegrees) {
        return seatSpot(x, z, yawDegrees, SEAT_DISTANCE);
    }

    /** Same, but at the given distance. */
    public static double[] seatSpot(double x, double z, float yawDegrees, double distance) {
        double r = Math.toRadians(yawDegrees);
        return new double[] {x - Math.sin(r) * distance, z + Math.cos(r) * distance};
    }

    /** Match started by a player: A 3 blocks ahead, B 3 blocks behind, each facing the other with the player between. */
    public static SeatPlacement playerMatch(double px, double pz, float playerYaw) {
        double[] a = seatSpot(px, pz, playerYaw, MATCH_SEAT_DISTANCE);
        double[] b = seatSpot(px, pz, playerYaw + 180f, MATCH_SEAT_DISTANCE);
        return facing(a[0], a[1], b[0], b[1]);
    }

    /** Match started from the console: A at the center, B 6 blocks along +x, each facing the other. */
    public static SeatPlacement consoleMatch(double cx, double cz) {
        return facing(cx, cz, cx + CONSOLE_SEAT_GAP, cz);
    }

    private static SeatPlacement facing(double ax, double az, double bx, double bz) {
        return new SeatPlacement(ax, az, yawFacing(ax, az, bx, bz), bx, bz, yawFacing(bx, bz, ax, az));
    }

    /** Yaw that makes something at the seat spot face the player standing at (px, pz). */
    public static float yawFacing(double fromX, double fromZ, double px, double pz) {
        return (float) Math.toDegrees(Math.atan2(-(px - fromX), pz - fromZ));
    }

    static net.minecraft.world.level.ChunkPos chunkOf(net.minecraft.world.phys.Vec3 p) {
        return new net.minecraft.world.level.ChunkPos((int) Math.floor(p.x) >> 4, (int) Math.floor(p.z) >> 4);
    }

    /** Chunks a match would force: the center (arena block or player) and both seats' chunks. */
    public static java.util.Set<net.minecraft.world.level.ChunkPos> chunksFor(net.minecraft.world.phys.Vec3 center, SeatPlacement p) {
        var s = new java.util.LinkedHashSet<net.minecraft.world.level.ChunkPos>();
        s.add(chunkOf(center));
        s.add(chunkOf(new net.minecraft.world.phys.Vec3(p.ax(), center.y, p.az())));
        s.add(chunkOf(new net.minecraft.world.phys.Vec3(p.bx(), center.y, p.bz())));
        return s;
    }

    /** Sets a chunk's forced flag; the server level's setChunkForced in the game, a fake in tests. */
    interface ChunkForcer { void set(int x, int z, boolean forced); }

    /** Forces every chunk in the set (start) or releases every one (cleanup). */
    static void setAllForced(java.util.Set<net.minecraft.world.level.ChunkPos> chunks, ChunkForcer f, boolean forced) {
        for (var c : chunks) f.set(c.x, c.z, forced);
    }
}
