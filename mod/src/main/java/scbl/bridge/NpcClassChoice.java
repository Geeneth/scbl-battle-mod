package scbl.bridge;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** MOD-58: which NPC class a seat gets. Free of Cobblemon types so it runs in plain unit tests. */
public final class NpcClassChoice {
    public static final String STANDARD = "cobblemon:standard";
    /** What NPCClasses.getByName takes: it adds the "cobblemon:" prefix itself. */
    public static final String STANDARD_LOOKUP_NAME = "standard";

    private NpcClassChoice() {}

    public static String missingLine() {
        return "[scbl] NPC class " + STANDARD + " not found, using random";
    }

    /** The looked-up standard class if there is one; otherwise logs one line and returns the fallback. */
    public static <T> T choose(T found, Supplier<T> fallback, Consumer<String> log) {
        if (found != null) return found;
        log.accept(missingLine());
        return fallback.get();
    }

    public static String spawnLine(String matchId, int seat, String classId) {
        return "[scbl] " + matchId + " seat=" + seat + " npc class=" + classId;
    }
}
