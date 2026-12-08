package scbl.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure helpers (no Minecraft types) for the battle log a model sees and the choice it returns. */
public final class Choices {
    private Choices() {}

    public record Choice(String kind, int index) {}

    private static final Pattern UUID_RE = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern CHOICE_RE = Pattern.compile("(move|switch) ([1-9][0-9]{0,8})");

    /**
     * The log a model may see. For each "|split|pN" with pN != seat, the line right after it
     * (the private exact-HP copy) is dropped. "|split|" lines themselves, "|request|", "|t:|"
     * and empty lines are dropped too. Only an allowlist of public protocol lines passes (the other seat's |pp_update| is dropped). Our own seat keeps its exact-HP line.
     */
    public static List<String> publicLog(List<String> showdownLines, String seat) {
        List<String> out = new ArrayList<>();
        boolean skipNext = false;
        for (String line : showdownLines) {
            if (skipNext) {
                skipNext = false;
                continue;
            }
            if (line == null || line.isEmpty()) continue;
            if (line.startsWith("|split|")) {
                skipNext = !line.substring("|split|".length()).equals(seat);
                continue;
            }
            if (!isPublic(line, seat)) continue;
            out.add(line);
        }
        return out;
    }

    private static final java.util.Set<String> PUBLIC_COMMANDS = java.util.Set.of(
            "switch", "drag", "move", "turn", "faint", "win", "tie", "player", "teamsize", "gen",
            "start", "upkeep", "detailschange", "replace", "cant", "swap", "rule", "tier");

    /** Allowlist: only known public protocol lines pass. Everything else (|pp_update|, |error|, ...) is dropped. */
    private static boolean isPublic(String line, String seat) {
        if (!line.startsWith("|")) return false;
        int end = line.indexOf('|', 1);
        String cmd = end < 0 ? line.substring(1) : line.substring(1, end);
        if (cmd.startsWith("-")) return true;
        if (cmd.equals("pp_update")) return end >= 0 && line.startsWith(seat + ":", end + 1);
        return PUBLIC_COMMANDS.contains(cmd);
    }

    /** Replaces every UUID that has an entry in the map with its name; unknown UUIDs are kept. */
    public static String rewriteIds(String text, Map<String, String> uuidToName) {
        Matcher m = UUID_RE.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = uuidToName.get(m.group());
            if (name == null) name = uuidToName.get(m.group().toLowerCase());
            m.appendReplacement(sb, Matcher.quoteReplacement(name != null ? name : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Accepts exactly "move N" or "switch N" with N >= 1, and nothing else. */
    public static Optional<Choice> parse(String choice) {
        if (choice == null) return Optional.empty();
        Matcher m = CHOICE_RE.matcher(choice);
        if (!m.matches()) return Optional.empty();
        return Optional.of(new Choice(m.group(1), Integer.parseInt(m.group(2))));
    }
}
