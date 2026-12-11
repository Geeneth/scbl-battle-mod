package scbl.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * MOD-56. Pure logic only: the spectator view on a real client was NOT seen in a game; Geeneth checks that live.
 */
class SpectatorsTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void addPutsTheUuidInTheSet() {
        Set<UUID> set = new HashSet<>();
        assertEquals(Spectators.Add.ADDED, Spectators.add(set, A, false));
        assertEquals(Set.of(A), set);
    }

    @Test
    void addingTheSamePlayerTwiceLeavesOneEntry() {
        Set<UUID> set = new HashSet<>();
        Spectators.add(set, A, false);
        assertEquals(Spectators.Add.ALREADY_WATCHING, Spectators.add(set, A, false));
        assertEquals(1, set.size());
    }

    @Test
    void aFinishedMatchIsRefused() {
        Set<UUID> set = new HashSet<>();
        assertEquals(Spectators.Add.MATCH_FINISHED, Spectators.add(set, A, true));
        assertTrue(set.isEmpty());
    }

    @Test
    void clearAllEmptiesTheSet() {
        Set<UUID> set = new HashSet<>(Set.of(A, B));
        Spectators.clearAll(set);
        assertTrue(set.isEmpty());
    }

    @Test
    void afterFinishAndCleanupNoSpectatorIsLeftAndNoOneCanJoin() {
        Set<UUID> set = new HashSet<>();
        Spectators.add(set, A, false);
        Spectators.add(set, B, false);
        // finish / abort / /scbl stop all end in Match.cleanup, which calls clearAll
        Spectators.clearAll(set);
        assertTrue(set.isEmpty());
        assertEquals(Spectators.Add.MATCH_FINISHED, Spectators.add(set, A, true));
        assertTrue(set.isEmpty());
    }
}
