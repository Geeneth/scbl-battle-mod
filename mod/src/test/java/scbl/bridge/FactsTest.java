package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MOD-47: which move and species facts go to the brain. Cobblemon's registries need a running game, so a table stands in. */
class FactsTest {
    private static final Map<String, Facts.MoveInfo> MOVES = Map.of(
            "flamethrower", new Facts.MoveInfo("Fire", "special", 90, "Flamethrower"),
            "slash", new Facts.MoveInfo("Normal", "physical", 70, "Slash"),
            "amnesia", new Facts.MoveInfo("Psychic", "status", 0),
            "shadowball", new Facts.MoveInfo("Ghost", "special", 80),
            "seismictoss", new Facts.MoveInfo("Fighting", "physical", 0));
    private static final Map<String, List<String>> SPECIES = Map.of(
            "Charizard", List.of("Fire", "Flying"), "Snorlax", List.of("Normal"), "Gengar", List.of("Ghost", "Poison"));
    private static final Facts.Registry REG = new Facts.Registry() {
        public Facts.MoveInfo move(String id) { return MOVES.get(id); }
        public List<String> types(String species) { return SPECIES.get(species); }
    };
    private static final List<String> LOG = List.of(
            "|switch|p1a: Charizard|Charizard, L50, F|153/153",
            "|switch|p2a: Snorlax|Snorlax, L50, M|100/100",
            "|move|p2a: Snorlax|Amnesia|p2a: Snorlax",
            "|move|p1a: Charizard|Slash|p2a: Snorlax");

    private static JsonObject build() {
        return Facts.build(REG, List.of("flamethrower", "slash"), List.of("Charizard"), LOG);
    }

    @Test
    void valuesForOwnMovesAndTypes() {
        JsonObject f = build();
        JsonObject md = f.getAsJsonObject("move_data");
        assertEquals("Fire", md.getAsJsonObject("flamethrower").get("type").getAsString());
        assertEquals("special", md.getAsJsonObject("flamethrower").get("category").getAsString());
        assertEquals(90, md.getAsJsonObject("flamethrower").get("power").getAsInt());
        assertEquals("Normal", md.getAsJsonObject("slash").get("type").getAsString());
        assertEquals("physical", md.getAsJsonObject("slash").get("category").getAsString());
        assertEquals(70, md.getAsJsonObject("slash").get("power").getAsInt());
        assertEquals("Psychic", md.getAsJsonObject("amnesia").get("type").getAsString());
        assertEquals("status", md.getAsJsonObject("amnesia").get("category").getAsString());
        JsonObject st = f.getAsJsonObject("species_types");
        assertEquals("[\"Fire\",\"Flying\"]", st.get("Charizard").toString());
        assertEquals("[\"Normal\"]", st.get("Snorlax").toString());
    }

    @Test
    void displayNameIsSentWhenKnownAndOmittedOtherwise() {
        JsonObject md = build().getAsJsonObject("move_data");
        assertEquals("Flamethrower", md.getAsJsonObject("flamethrower").get("name").getAsString());
        assertFalse(md.getAsJsonObject("amnesia").has("name"));
    }

    @Test
    void gengarIsKnownToTheRegistry() {
        JsonObject f = Facts.build(REG, List.of(), List.of("Gengar"), List.of());
        assertEquals("[\"Ghost\",\"Poison\"]", f.getAsJsonObject("species_types").get("Gengar").toString());
    }

    @Test
    void neverRevealedPokemonAndMovesAreAbsent() {
        // Gengar is in the registry and Shadow Ball too, but neither was sent out or used.
        String json = build().toString().toLowerCase();
        assertFalse(json.contains("gengar"));
        assertFalse(json.contains("poison"));
        assertFalse(json.contains("shadowball"));
        assertFalse(json.contains("seismictoss"));
    }

    @Test
    void unknownMovesAndSpeciesAreSkipped() {
        JsonObject f = Facts.build(REG, List.of("notamove"), List.of("Missingno"), List.of("|move|p2a: X|Not A Move|p1a: Y"));
        assertEquals(0, f.getAsJsonObject("move_data").size());
        assertEquals(0, f.getAsJsonObject("species_types").size());
    }

    @Test
    void moveNamesInTheLogBecomeIds() {
        assertEquals("seismictoss", Facts.toId("Seismic Toss"));
        assertEquals("uturn", Facts.toId("U-turn"));
        JsonObject f = Facts.build(REG, List.of(), List.of(), List.of("|move|p2a: Snorlax|Seismic Toss|p1a: Charizard"));
        assertEquals(0, f.getAsJsonObject("move_data").getAsJsonObject("seismictoss").get("power").getAsInt());
    }

    @Test
    void speciesNameWithFormOrGenderSuffix() {
        JsonObject f = Facts.build(REG, List.of(), List.of(), List.of("|switch|p2a: Zap|Charizard, L50, F|100/100"));
        assertTrue(f.getAsJsonObject("species_types").has("Charizard"));
    }
}
