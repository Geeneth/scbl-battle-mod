package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

class ResultInfoTest {
    @Test
    void modelWinnerNamed() {
        JsonObject b = ResultInfo.body("m", "p2", "random", "deepseek-flash", "ended", 5, 9);
        assertEquals("p2", b.get("winner").getAsString());
        assertEquals("deepseek-flash", b.get("winner_name").getAsString());
        assertEquals("random", b.getAsJsonObject("seats").get("p1").getAsString());
        assertEquals("deepseek-flash", b.getAsJsonObject("seats").get("p2").getAsString());
    }

    @Test
    void playerWinIsNotNone() {
        JsonObject b = ResultInfo.body("m", "p2", "random", "Steve", "victory", 5, 9);
        assertEquals("Steve", b.get("winner_name").getAsString());
    }

    @Test
    void abortedHasNullName() {
        JsonObject b = ResultInfo.body("m", "none", "random", "random", "aborted", 5, 9);
        assertTrue(b.get("winner_name").isJsonNull());
        assertEquals("aborted", b.get("reason").getAsString());
    }
}
