package scbl.bridge;

import com.google.gson.JsonObject;

/** MOD-37: who won, by name, for the result line. Pure so it can be unit tested. */
final class ResultInfo {
    private ResultInfo() {}

    /**
     * @param winnerSeat "p1", "p2" or "none"
     * @param p1Name model id or player name of seat p1 (null if unknown)
     * @param p2Name model id or player name of seat p2 (null if unknown)
     */
    static JsonObject body(String id, String winnerSeat, String p1Name, String p2Name, String reason,
                           int turns, long durationS) {
        JsonObject b = new JsonObject();
        b.addProperty("match_id", id);
        b.addProperty("winner", winnerSeat);
        String name = "p1".equals(winnerSeat) ? p1Name : "p2".equals(winnerSeat) ? p2Name : null;
        b.addProperty("winner_name", name); // null only for a draw or an aborted match
        JsonObject seats = new JsonObject();
        seats.addProperty("p1", p1Name);
        seats.addProperty("p2", p2Name);
        b.add("seats", seats);
        b.addProperty("reason", reason);
        b.addProperty("turns", turns);
        b.addProperty("duration_s", durationS);
        return b;
    }
}
