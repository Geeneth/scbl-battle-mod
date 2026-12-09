package scbl.bridge;

/** Stall-fallback timing, kept free of Cobblemon types so it can be unit tested. */
final class Stall {
    static final int TICKS = 20 * 15; // an answered request that never changes is redone at random after 15 s

    static final int MAX_FALLBACKS = 3; // a request that rejects this many stall fallbacks in a row ends the match
    /** Extra wait, beyond the model deadline plus the mod's margin, before a match with no new request counts as frozen. */
    static final int STUCK_GRACE_MS = 120_000;
    static final int MAX_TICKS_MODELS = 20 * 60 * 60; // a model-vs-model match may run 60 minutes
    static final int MAX_TICKS_PLAYER = 20 * 60 * 30; // a match with a player, 30 minutes

    private Stall() {}

    /**
     * True when a seat we already answered for its current request has mustChoose set again. Cobblemon's
     * BattleActor.turn() does that (and clears the actor's responses) when its message pacing reaches |turn|, which
     * can be seconds after the request arrived, so a fast seat's early answer is lost while the slow seat thinks.
     */
    static boolean answerWiped(boolean answered, boolean mustChoose, boolean wait) {
        return answered && mustChoose && !wait;
    }

    /** True when the stall fallbacks already sent for one request are used up, so the next stall aborts the match. */
    static boolean exhausted(int fallbacksSent) {
        return fallbacksSent >= MAX_FALLBACKS;
    }

    /** Ticks without a new request after which the match is frozen: deadline + the mod's margin + 120 s. */
    static long stuckTicks(int deadlineMs) {
        return ((long) deadlineMs + BrainClient.MARGIN.toMillis() + STUCK_GRACE_MS) / 50;
    }

    /** True when no seat has been given a new request for too long (model-vs-model matches only). */
    static boolean stuck(long tick, long lastProgressTick, int deadlineMs) {
        return tick - lastProgressTick > stuckTicks(deadlineMs);
    }

    /** The hard cap on a match's length in ticks: 60 minutes between two models, 30 with a player. */
    static int maxTicks(boolean hasHuman) {
        return hasHuman ? MAX_TICKS_PLAYER : MAX_TICKS_MODELS;
    }

    /**
     * True when an answered request has sat unchanged too long. The clock starts when the last seat that
     * needed to answer did (the other seat's slow thinking must not count), so it is the later of the two apply ticks.
     * ownApplied is -1 if this seat has no applied answer; oppApplied is -1 if the other seat has none to wait for.
     */
    static boolean stalled(long tick, long ownApplied, long oppApplied) {
        return ownApplied >= 0 && tick - Math.max(ownApplied, oppApplied) > TICKS;
    }
}
