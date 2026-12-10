package scbl.bridge;

import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.Species;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Facts.Registry backed by Cobblemon's own move and species registries, so values match the game version. */
final class CobblemonRegistry implements Facts.Registry {
    @Override
    public Facts.MoveInfo move(String id) {
        MoveTemplate m = Moves.getByName(id);
        if (m == null) return null;
        return new Facts.MoveInfo(cap(m.getElementalType().getName()),
                m.getDamageCategory().getName().toLowerCase(Locale.ROOT), m.getPower(),
                m.getDisplayName().getString());
    }

    @Override
    public List<String> types(String species) {
        Species s = PokemonSpecies.getByName(Facts.toId(species));
        if (s == null) return null;
        List<String> out = new ArrayList<>();
        for (ElementalType t : s.getTypes()) out.add(cap(t.getName()));
        return out;
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1).toLowerCase(Locale.ROOT);
    }
}
