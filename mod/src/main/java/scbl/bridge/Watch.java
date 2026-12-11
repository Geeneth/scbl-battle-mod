package scbl.bridge;

import java.util.List;

/** Which match /scbl watch picks, kept free of Cobblemon types so it can be unit tested. */
final class Watch {
    enum Kind { WATCH, ASK_WHICH, NONE_RUNNING, UNKNOWN_ID, ALREADY_IN_BATTLE }

    /** What to do; {@code id} is set for WATCH, {@code ids} for ASK_WHICH. */
    record Outcome(Kind kind, String id, List<String> ids) {
        String message() {
            return switch (kind) {
                case WATCH -> "watching " + id;
                case ASK_WHICH -> "several matches are running, pick one: /scbl watch <id>. Running: " + String.join(", ", ids);
                case NONE_RUNNING -> "no match is running";
                case UNKNOWN_ID -> "no running match " + id;
                case ALREADY_IN_BATTLE -> "you are in a battle, so you cannot watch another";
            };
        }
    }

    private Watch() {}

    /** @param requestedId the id the player typed, or null; @param running ids of running model-vs-model matches */
    static Outcome choose(boolean playerInBattle, String requestedId, List<String> running) {
        if (playerInBattle) return new Outcome(Kind.ALREADY_IN_BATTLE, null, List.of());
        if (running.isEmpty()) return new Outcome(Kind.NONE_RUNNING, null, List.of());
        if (requestedId != null)
            return running.contains(requestedId)
                    ? new Outcome(Kind.WATCH, requestedId, List.of())
                    : new Outcome(Kind.UNKNOWN_ID, requestedId, List.of());
        if (running.size() == 1) return new Outcome(Kind.WATCH, running.get(0), List.of());
        return new Outcome(Kind.ASK_WHICH, null, List.copyOf(running));
    }
}
