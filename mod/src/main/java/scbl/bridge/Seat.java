package scbl.bridge;

import com.cobblemon.mod.common.api.npc.NPCClasses;
import com.cobblemon.mod.common.battles.ShowdownActionRequest;
import com.cobblemon.mod.common.battles.ShowdownActionResponse;
import com.cobblemon.mod.common.battles.ai.RandomBattleAI;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.cobblemon.mod.common.entity.npc.NPCBattleActor;
import com.cobblemon.mod.common.entity.npc.NPCEntity;
import com.cobblemon.mod.common.entity.npc.NPCPlayerModelType;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** One model's seat: an NPC-backed battle actor. The tick loop in Match owns asking and answering. */
public class Seat extends NPCBattleActor {
    public final String modelId;
    public final String displayName;
    /** The last request handed to the brain (or skipped as a wait). */
    public ShowdownActionRequest lastAsked;
    public CompletableFuture<JsonObject> inFlight;
    /** Match tick at which an answer was last applied for lastAsked; -1 if none. */
    public long appliedTick = -1;
    /** The choice text last applied for lastAsked (for the stall log line); null if none. */
    public String lastChoice;
    /** What was last handed to setActionResponses for lastAsked, kept so it can be applied again if Cobblemon wipes it. */
    public List<ShowdownActionResponse> lastResponses;
    /** Stall fallbacks sent for lastAsked that did not get it accepted; reset on every new request. */
    public int stallFallbacks;

    /** The yaw this seat was told to face; the hold re-applies it. */
    public float wantedYaw;

    private Seat(NPCEntity npc, List<BattlePokemon> team, String modelId, String displayName) {
        super(npc, team, 5, new RandomBattleAI());
        this.modelId = modelId;
        this.displayName = displayName;
    }

    public static Seat spawn(ServerLevel level, Vec3 pos, String modelId, String displayName, List<BattlePokemon> team,
                             Optional<Skins.Skin> skin) {
        NPCEntity npc = new NPCEntity(level);
        npc.setNpc(NPCClasses.random());
        // The skin travels in the entity data, so no resource pack is needed. A failure keeps the default look.
        skin.ifPresent(s -> {
            try {
                npc.loadTexture(s.file().toUri(), s.slim() ? NPCPlayerModelType.SLIM : NPCPlayerModelType.DEFAULT);
            } catch (Exception e) { // Kotlin does not declare the IOException
                ScblBridge.LOG.info(Skins.fallbackLine(modelId, "cannot apply file"));
            }
        });
        npc.setPos(pos.x, pos.y, pos.z);
        npc.setCustomName(Component.literal(displayName));
        level.addFreshEntity(npc);
        return new Seat(npc, team, modelId, displayName);
    }

    /** MOD-55: the one place that turns a seat. Sets body yaw, head yaw, body-rotation and the previous-tick values together. */
    public void face(float yaw) {
        wantedYaw = yaw;
        NPCEntity n = getNpc();
        n.setYRot(yaw);
        n.setXRot(0f);
        n.setYHeadRot(yaw);
        n.setYBodyRot(yaw);
        n.yRotO = yaw;
        n.xRotO = 0f;
        n.yHeadRotO = yaw;
        n.yBodyRotO = yaw;
    }

    /** Logs the NPC's current angles (with a drifted marker when they differ from the wanted yaw). */
    public String facingLine(String matchId, int index) {
        NPCEntity n = getNpc();
        return Facing.line(matchId, index, wantedYaw, n.getYRot(), n.getYHeadRot(), n.yBodyRot);
    }

    public boolean drifted() {
        NPCEntity n = getNpc();
        return Facing.drifted(wantedYaw, n.getYRot(), n.getYHeadRot(), n.yBodyRot);
    }

    /** Spike rule: never answer on the server thread from here; Match's tick loop asks the brain. */
    @Override
    public void onChoiceRequested() {}
}
