package scbl.bridge;

/** Stall-fallback timing, kept free of Cobblemon types so it can be unit tested. */
final class Stall {
    static final int TICKS = 20 * 15; // an answered request that never changes is redone at random after 15 s

    private Stall() {}

    /**
     * True when an answered request has sat unchanged too long. The clock starts when the last seat that
     * needed to answer did (the other seat's slow thinking must not count), so it is the later of the two apply ticks.
     * ownApplied is -1 if this seat has no applied answer; oppApplied is -1 if the other seat has none to wait for.
     */
    static boolean stalled(long tick, long ownApplied, long oppApplied) {
        return ownApplied >= 0 && tick - Math.max(ownApplied, oppApplied) > TICKS;
    }
}
