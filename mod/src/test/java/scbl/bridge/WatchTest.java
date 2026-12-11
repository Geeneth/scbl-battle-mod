package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class WatchTest {
    @Test
    void idGivenWatchesThatMatch() {
        var o = Watch.choose(false, "b", List.of("a", "b"));
        assertEquals(Watch.Kind.WATCH, o.kind());
        assertEquals("b", o.id());
    }

    @Test
    void noIdAndOneRunningWatchesIt() {
        var o = Watch.choose(false, null, List.of("a"));
        assertEquals(Watch.Kind.WATCH, o.kind());
        assertEquals("a", o.id());
    }

    @Test
    void noIdAndSeveralRunningAsksWhich() {
        var o = Watch.choose(false, null, List.of("a", "b"));
        assertEquals(Watch.Kind.ASK_WHICH, o.kind());
        assertEquals(List.of("a", "b"), o.ids());
        assertTrue(o.message().contains("a") && o.message().contains("b"));
    }

    @Test
    void nothingRunning() {
        assertEquals(Watch.Kind.NONE_RUNNING, Watch.choose(false, null, List.of()).kind());
        assertEquals(Watch.Kind.NONE_RUNNING, Watch.choose(false, "a", List.of()).kind());
    }

    @Test
    void unknownId() {
        var o = Watch.choose(false, "zzz", List.of("a"));
        assertEquals(Watch.Kind.UNKNOWN_ID, o.kind());
        assertTrue(o.message().contains("zzz"));
    }

    @Test
    void playerInBattleCannotWatch() {
        assertEquals(Watch.Kind.ALREADY_IN_BATTLE, Watch.choose(true, "a", List.of("a")).kind());
        assertEquals(Watch.Kind.ALREADY_IN_BATTLE, Watch.choose(true, null, List.of()).kind());
    }
}
