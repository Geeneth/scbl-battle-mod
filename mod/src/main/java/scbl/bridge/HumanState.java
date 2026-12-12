package scbl.bridge;

import java.util.List;

/**
 * MOD-59: the "state" log line for player matches. Plain values only (no Cobblemon types) so JUnit can check the exact
 * text and the pacing. Logs when a value changed (at most once a second) and every 10 s while the match has made no
 * progress for 20 s or more. The caller stops calling it when the match ends.
 */
final class HumanState {
    static final int MIN_GAP_TICKS = 20;
    static final int QUIET_START_TICKS = 20 * 20;
    static final int QUIET_EVERY_TICKS = 10 * 20;

    private String lastValues;
    private long lastLogTick = Long.MIN_VALUE / 2;

    /** req is "none", "choose" or "wait". */
    static String reqKind(boolean hasRequest, boolean wait) {
        return !hasRequest ? "none" : wait ? "wait" : "choose";
    }

    static String values(int turn, String humanReq, boolean humanMustChoose, int responses, String npcReq,
            boolean npcMustChoose, boolean npcApplied) {
        return "turn=" + turn + " human(req=" + humanReq + " mustChoose=" + humanMustChoose + " responses=" + responses
                + ") npc(req=" + npcReq + " mustChoose=" + npcMustChoose + " applied=" + npcApplied + ")";
    }

    static String line(String id, String values, long quietSeconds) {
        return "[scbl] " + id + " state " + values + " quiet=" + quietSeconds;
    }

    void update(long tick, long lastProgressTick, String id, String values, List<String> out) {
        long quietTicks = Math.max(0, tick - lastProgressTick);
        long since = tick - lastLogTick;
        boolean changed = !values.equals(lastValues);
        boolean log = changed ? since >= MIN_GAP_TICKS : quietTicks >= QUIET_START_TICKS && since >= QUIET_EVERY_TICKS;
        if (!log) return;
        lastValues = values;
        lastLogTick = tick;
        out.add(line(id, values, quietTicks / 20));
    }
}
