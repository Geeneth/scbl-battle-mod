package scbl.bridge;

import java.util.Set;
import java.util.UUID;

/**
 * MOD-56: what /scbl watch does to a match's spectator set, and what the end of a match does to it. Plain values only
 * (no Cobblemon types) so it can be unit tested. The set is PokemonBattle.getSpectators(): UUIDs and nothing else.
 */
final class Spectators {
    enum Add { ADDED, ALREADY_WATCHING, MATCH_FINISHED }

    private Spectators() {}

    /** Adds the player to a running match's spectator set. A finished match is refused and the set is left alone. */
    static Add add(Set<UUID> spectators, UUID player, boolean matchFinished) {
        if (matchFinished) return Add.MATCH_FINISHED;
        return spectators.add(player) ? Add.ADDED : Add.ALREADY_WATCHING;
    }

    /** Called from Match.cleanup: Cobblemon never empties the set itself (only a player's RemoveSpectatorPacket does). */
    static void clearAll(Set<UUID> spectators) {
        spectators.clear();
    }
}
