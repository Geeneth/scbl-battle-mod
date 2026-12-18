package scbl.bridge;

import java.util.List;

/**
 * MOD-52: per-tick watch on the human seat of a player match. Plain values only (no Cobblemon types) so it can be
 * unit tested. It logs once per request when the human's choice is seen and once when the NPC is waiting for the
 * human, and says when the match is frozen.
 *
 * Slow human vs stall: the 10 minute clock runs only when the NPC's answer is applied AND the human's answer has been
 * seen for this request. While the human has not answered, the NPC is only waiting for them, so the clock is held at
 * "now" and the match is never ended early (the 30 minute cap still bounds it). "Human answered" is a latch per
 * request: once responses were seen, a later wipe by Cobblemon cannot turn it back into "slow human". When Cobblemon
 * dispatches the choices it nulls the actor's request, which also counts as answered.
 */
final class HumanWatch {
    private Object req;
    private int reqTurn;
    private boolean reqWait;
    private boolean answered;
    private boolean answeredLogged;
    private boolean choiceSeenLogged;
    private boolean waitLogged;
    private long quietSince;

    /** True if the stall fallback must leave the NPC alone: the human is still choosing. */
    static boolean holdNpcFallback(boolean hasHuman, boolean humanAnswered) {
        return hasHuman && !humanAnswered;
    }

    boolean answered() {
        return answered;
    }

    /**
     * Adds log lines (exact text from Stall) to out; returns true when the match is frozen and should end as stalled.
     * MOD-59: "answered" needs real evidence: responses on a choose request, or a choose request that turned into
     * null/wait (Cobblemon dispatched it). Swapping one choose request for another (the opening request is replaced a
     * second or two after the start) is not an answer. A null or wait request with no earlier choose request is not
     * an answer either.
     */
    boolean update(long tick, Object request, boolean wait, boolean hasResponses, boolean npcApplied,
            long lastProgressTick, String id, int turn, List<String> out) {
        boolean real = request != null && !wait;
        if (request != req) {
            boolean prevReal = req != null && !reqWait;
            boolean dispatched = prevReal && !real && !answeredLogged;
            if (dispatched) out.add(Stall.humanAnsweredLine(id, reqTurn));
            boolean carry = prevReal ? !real : answered && !real;
            req = request;
            reqTurn = turn;
            reqWait = wait;
            answered = carry;
            answeredLogged = dispatched || (carry && answeredLogged);
            choiceSeenLogged = false;
            waitLogged = false;
            quietSince = tick;
        }
        if (real && hasResponses && !choiceSeenLogged) {
            choiceSeenLogged = true;
            out.add(Stall.humanChoiceSeenLine(id, turn));
        }
        if (real && hasResponses && !answered) {
            answered = true;
            answeredLogged = true;
            quietSince = tick;
            out.add(Stall.humanAnsweredLine(id, turn));
        }
        if (Stall.waitingForHuman(npcApplied, answered)) {
            if (!waitLogged) {
                waitLogged = true;
                out.add(Stall.waitingForHumanLine(id, turn));
            }
            quietSince = tick;
            return false;
        }
        return Stall.humanStalled(tick, npcApplied, answered, Math.max(quietSince, lastProgressTick));
    }
}
