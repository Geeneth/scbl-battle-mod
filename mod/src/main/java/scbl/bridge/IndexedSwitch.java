package scbl.bridge;

import com.cobblemon.mod.common.battles.ActiveBattlePokemon;
import com.cobblemon.mod.common.battles.ShowdownActionResponse;
import com.cobblemon.mod.common.battles.ShowdownActionResponseType;
import com.cobblemon.mod.common.battles.ShowdownMoveset;

/**
 * "switch N" with N taken from the current request's side.pokemon order, which is the order Showdown uses.
 * Cobblemon's own SwitchActionResponse counts in the team's original order, which is wrong after any switch.
 */
public final class IndexedSwitch extends ShowdownActionResponse {
    public final int index;

    public IndexedSwitch(int index) {
        super(ShowdownActionResponseType.SWITCH);
        this.index = index;
    }

    @Override
    public boolean isValid(ActiveBattlePokemon active, ShowdownMoveset moveset, boolean forceSwitch) {
        return index >= 1;
    }

    @Override
    public String toShowdownString(ActiveBattlePokemon active, ShowdownMoveset moveset) {
        return "switch " + index;
    }
}
