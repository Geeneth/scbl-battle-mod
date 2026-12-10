package scbl.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Public move and type facts for the brain's prompt (MOD-47). Pure: no Minecraft or Cobblemon types, so a
 * plain unit test covers it; the game's registries plug in through {@link Registry}.
 * Only the seat's own moves and Pokémon, and what the public log already showed, are looked up (invariant 1).
 */
public final class Facts {
    private Facts() {}

    /** type as "Fire"; name is the display name ("Fire Spin") or null; category "physical", "special" or "status"; power 0 when it has no fixed power. */
    public record MoveInfo(String type, String category, double power, String name) {
        public MoveInfo(String type, String category, double power) {
            this(type, category, power, null);
        }
    }

    public interface Registry {
        /** The move with this id ("flamethrower"), or null if unknown. */
        MoveInfo move(String id);

        /** The types of this species ("Charizard" gives Fire, Flying), or null if unknown. */
        List<String> types(String species);
    }

    /** Showdown id: lower case letters and digits only. */
    public static String toId(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * {"move_data": {id: {type, category, power, name?}}, "species_types": {species: [types]}} for the own moves and
     * species plus every move and Pokémon in the (already public) log.
     */
    public static JsonObject build(Registry reg, Collection<String> ownMoveIds, Collection<String> ownSpecies,
                                   List<String> publicLog) {
        Set<String> moves = new LinkedHashSet<>();
        Set<String> species = new LinkedHashSet<>(ownSpecies);
        for (String id : ownMoveIds) moves.add(toId(id));
        for (String line : publicLog) {
            String[] p = line.split("\\|", -1);
            if (p.length < 4) continue;
            if (p[1].equals("move")) {
                moves.add(toId(p[3]));
            } else if ((p[1].equals("switch") || p[1].equals("drag")) && p.length >= 5) {
                species.add(p[3].split(",", 2)[0].trim());
            }
        }
        JsonObject moveData = new JsonObject();
        for (String id : moves) {
            MoveInfo m = id.isEmpty() ? null : reg.move(id);
            if (m == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("type", m.type());
            o.addProperty("category", m.category());
            o.addProperty("power", m.power());
            if (m.name() != null && !m.name().isBlank()) o.addProperty("name", m.name());
            moveData.add(id, o);
        }
        JsonObject speciesTypes = new JsonObject();
        for (String s : species) {
            List<String> t = s.isEmpty() ? null : reg.types(s);
            if (t == null || t.isEmpty()) continue;
            JsonArray a = new JsonArray();
            t.forEach(a::add);
            speciesTypes.add(s, a);
        }
        JsonObject out = new JsonObject();
        out.add("move_data", moveData);
        out.add("species_types", speciesTypes);
        return out;
    }
}
