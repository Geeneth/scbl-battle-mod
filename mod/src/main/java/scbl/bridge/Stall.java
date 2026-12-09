package scbl.bridge;

/** Stall-fallback timing, kept free of Cobblemon types so it can be unit tested. */
final class Stall {
    static final int TICKS = 20 * 15; // an answered request that never changes is redone at random after 15 s

    static final int MAX_FALLBACKS = 3; // a request that rejects this many stall fallbacks in a row ends the match
    static final int STUCK_TICKS = 20 * 60 * 5; // no seat got a new request for 5 minutes: the match is frozen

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

    /** True when no seat has been given a new request for too long (model-vs-model matches only). */
    static boolean stuck(long tick, long lastProgressTick) {
        return tick - lastProgressTick > STUCK_TICKS;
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
