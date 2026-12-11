package scbl.bridge;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.battles.ActiveBattlePokemon;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.battles.InBattleMove;
import com.cobblemon.mod.common.battles.MoveActionResponse;
import com.cobblemon.mod.common.battles.MoveTarget;
import com.cobblemon.mod.common.battles.ShowdownActionRequest;
import com.cobblemon.mod.common.battles.ShowdownActionResponse;
import com.cobblemon.mod.common.battles.ShowdownMoveset;
import com.cobblemon.mod.common.battles.ShowdownPokemon;
import com.cobblemon.mod.common.battles.SuccessfulBattleStart;
import com.cobblemon.mod.common.battles.Targetable;
import com.cobblemon.mod.common.battles.ai.RandomBattleAI;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** One model-vs-model match: arena chunk, two seats, the per-tick seat loop, and end/cleanup. */
public final class Match {
    static final int DESPAWN_TICKS = 200; // 10 s after the end
    private static final RandomBattleAI RANDOM = new RandomBattleAI();

    public final String id;
    final MinecraftServer server;
    final ServerLevel level;
    final BrainClient brain;
    final int deadlineMs;
    /** Both model seats in a model-vs-model match; in a player challenge only seats[0] is set. */
    final Seat[] seats = new Seat[2];
    /** The human's side in a player challenge, else null. */
    BattleActor human;
    final Set<ChunkPos> chunks = new java.util.LinkedHashSet<>();
    PokemonBattle battle;
    long tick;
    long endAtTick = -1;
    /** Last tick at which any seat was given a new request. */
    long lastProgressTick;
    boolean finished;
    private boolean turnOneLogged;
    /** Human path (MOD-52): the human's current request, whether it has answered it, and when anything last happened. */
    private final HumanWatch humanWatch = new HumanWatch();
    /** Non-op challenger whose active-challenge slot this match holds; freed in cleanup. */
    String challenger;
    String winner = "none";
    String reason = "";
    private final long startNanos = System.nanoTime();

    private Match(String id, MinecraftServer server, ServerLevel level, BrainClient brain, int deadlineMs) {
        this.id = id;
        this.server = server;
        this.level = level;
        this.brain = brain;
        this.deadlineMs = deadlineMs;
    }

    public static ChunkPos chunkOf(Vec3 p) {
        return new ChunkPos((int) Math.floor(p.x) >> 4, (int) Math.floor(p.z) >> 4);
    }

    public static Set<ChunkPos> chunksFor(Vec3 center, Challenge.SeatPlacement p) { return Challenge.chunksFor(center, p); }

    static void setAllForced(Set<ChunkPos> chunks, Challenge.ChunkForcer f, boolean forced) { Challenge.setAllForced(chunks, f, forced); }

    /** Forces the chunks, spawns both seats at the placement (facing each other), starts the battle and registers the match. */
    public static Match start(MinecraftServer server, ServerLevel level, Vec3 center, Challenge.SeatPlacement place, String id, BrainClient brain,
                              int deadlineMs, String modelA, List<BattlePokemon> teamA,
                              String modelB, List<BattlePokemon> teamB) throws IllegalStateException {
        Match m = new Match(id, server, level, brain, deadlineMs);
        try {
            m.chunks.addAll(chunksFor(center, place));
            // Spike rule: with nobody online vanilla stops ticking entities unless the chunk is force-loaded.
            setAllForced(m.chunks, level::setChunkForced, true);
            // Skin files are read here, once per model, as the match starts: never on the server tick loop.
            var skinA = Skins.load(ScblBridge.skinsDir(), modelA, ScblBridge.LOG::info);
            var skinB = modelB.equals(modelA) ? skinA : Skins.load(ScblBridge.skinsDir(), modelB, ScblBridge.LOG::info);
            m.seats[0] = Seat.spawn(level, new Vec3(place.ax(), center.y, place.az()), modelA, modelA, teamA, skinA);
            m.seats[0].face(place.ayaw());
            ScblBridge.LOG.info(m.seats[0].facingLine(id, 0));
            m.seats[1] = Seat.spawn(level, new Vec3(place.bx(), center.y, place.bz()), modelB, modelB, teamB, skinB);
            m.seats[1].face(place.byaw());
            ScblBridge.LOG.info(m.seats[1].facingLine(id, 1));
            var result = BattleRegistry.startBattle(BattleFormat.Companion.getGEN_9_SINGLES(),
                    new BattleSide(m.seats[0]), new BattleSide(m.seats[1]), false);
            if (!(result instanceof SuccessfulBattleStart s)) throw new IllegalStateException("battle did not start: " + result);
            m.battle = s.getBattle();
        } catch (RuntimeException e) {
            m.cleanup();
            throw e;
        }
        ScblBridge.MATCHES.put(id, m);
        ScblBridge.LOG.info("[scbl] {} started", id);
        return m;
    }

    /** A player challenge: one model seat 4 blocks in front of the player, facing them. */
    public static Match startChallenge(MinecraftServer server, ServerLevel level, Vec3 playerPos, float playerYaw,
                                       String id, BrainClient brain, int deadlineMs, String model,
                                       List<BattlePokemon> team, BattleActor human) throws IllegalStateException {
        Match m = new Match(id, server, level, brain, deadlineMs);
        try {
            double[] spot = Challenge.seatSpot(playerPos.x, playerPos.z, playerYaw);
            Vec3 pos = new Vec3(spot[0], playerPos.y, spot[1]);
            m.chunks.add(chunkOf(playerPos));
            m.chunks.add(chunkOf(pos));
            // Spike rule: force-load the chunks so the NPC keeps ticking.
            for (ChunkPos c : m.chunks) level.setChunkForced(c.x, c.z, true);
            // Skin file read here at match start, not on the tick loop.
            m.seats[0] = Seat.spawn(level, pos, model, model, team, Skins.load(ScblBridge.skinsDir(), model, ScblBridge.LOG::info));
            m.seats[0].face(Challenge.yawFacing(pos.x, pos.z, playerPos.x, playerPos.z));
            ScblBridge.LOG.info(m.seats[0].facingLine(id, 0));
            m.human = human;
            var result = BattleRegistry.startBattle(BattleFormat.Companion.getGEN_9_SINGLES(),
                    new BattleSide(m.seats[0]), new BattleSide(human), false);
            if (!(result instanceof SuccessfulBattleStart s)) throw new IllegalStateException("battle did not start: " + result);
            m.battle = s.getBattle();
        } catch (RuntimeException e) {
            m.cleanup();
            throw e;
        }
        ScblBridge.MATCHES.put(id, m);
        ScblBridge.LOG.info("[scbl] {} started", id);
        return m;
    }

    public Seat seatOf(BattleActor actor) {
        for (Seat s : seats) if (s == actor) return s;
        return null;
    }

    public int turn() {
        return battle == null ? 0 : battle.getTurn();
    }

    // ---- per tick ----

    /** Called once per END_SERVER_TICK. Returns true when the match is over and cleaned up. */
    boolean tick() {
        tick++;
        if (!finished) {
            holdFacing();
            if (battle.getEnded()) {
                BattleActor w = battle.getWinners().isEmpty() ? null : battle.getWinners().get(0);
                finish(w, "ended");
            } else if (tick > Stall.maxTicks(human != null)) {
                abort("timeout");
            } else if (human != null && trackHuman()) {
                ScblBridge.LOG.warn("[scbl] {} no progress for {} min after both sides answered, ending", id,
                        Stall.HUMAN_STALL_TICKS / 20 / 60);
                abort("stalled");
            } else if (human == null && Stall.stuck(tick, lastProgressTick, deadlineMs)) {
                ScblBridge.LOG.warn("[scbl] {} no new request for {} s, ending", id, Stall.stuckTicks(deadlineMs) / 20);
                abort("stalled");
            } else {
                for (Seat seat : seats) if (seat != null) driveSeat(seat);
            }
        }
        if (finished && tick >= endAtTick) {
            cleanup();
            ScblBridge.LOG.info("[scbl] {} cleaned up", id);
            return true;
        }
        return false;
    }

    /**
     * MOD-55: EasyNPC goals (look at player, look around) can turn an NPC. Once a second, any seat whose angles
     * drifted is turned back; the first time the battle reaches turn 1 the angles are logged (drifted if they changed).
     */
    private void holdFacing() {
        if (!turnOneLogged && battle != null && turn() >= 1) {
            turnOneLogged = true;
            for (int i = 0; i < seats.length; i++)
                if (seats[i] != null) ScblBridge.LOG.info(seats[i].facingLine(id, i));
        }
        if (!Facing.holdDue(tick)) return;
        for (Seat s : seats) {
            try {
                if (s != null && s.getNpc() != null && s.drifted()) s.face(s.wantedYaw);
            } catch (RuntimeException e) {
                ScblBridge.LOG.warn("[scbl] {} facing hold failed: {}", id, e.toString());
            }
        }
    }

    private boolean npcApplied() {
        Seat s = seats[0];
        return s != null && s.getRequest() != null && s.getRequest() == s.lastAsked && s.appliedTick >= 0;
    }

    /** MOD-52: logs the human path once per turn and returns true when the player match is frozen (see HumanWatch). */
    private boolean trackHuman() {
        ShowdownActionRequest r = human.getRequest();
        List<String> lines = new ArrayList<>();
        boolean frozen = humanWatch.update(tick, r, r != null && r.getWait(), !human.getResponses().isEmpty(),
                npcApplied(), lastProgressTick, id, turn(), lines);
        for (String l : lines) ScblBridge.LOG.info(l);
        return frozen;
    }

    private void driveSeat(Seat seat) {
        if (finished) return; // the other seat's turn in this tick may have just aborted the match
        ShowdownActionRequest req = seat.getRequest();
        if (req == null) return;
        if (req == seat.lastAsked) {
            if (Stall.answerWiped(seat.appliedTick >= 0, seat.getMustChoose(), req.getWait()) && seat.lastResponses != null) {
                // MOD-41: Cobblemon's turn() ran after we answered and cleared the answer (it does that when its message
                // pacing reaches |turn|, seconds after the request). Showdown never got it; give it the same answer again.
                ScblBridge.LOG.info("[scbl] {} {} answer was cleared by Cobblemon, applying it again", id, seat.getShowdownId());
                try {
                    seat.appliedTick = tick;
                    seat.setActionResponses(seat.lastResponses);
                } catch (RuntimeException e) {
                    ScblBridge.LOG.error("[scbl] re-apply failed for {}: {}", seat.getShowdownId(), e.toString());
                    seat.lastResponses = null; // the stall fallback takes over
                }
                return;
            }
            // Answered but the request never changed: Showdown rejected it (or the reply was lost). Don't wait forever.
            // MOD-52: a human who has not answered yet is the other side's own business, like a slow model seat.
            if (HumanWatch.holdNpcFallback(human != null, humanWatch.answered())) return;
            Seat opp = seats[0] == seat ? seats[1] : seats[0];
            ShowdownActionRequest oreq = opp == null ? null : opp.getRequest();
            boolean oppDone = opp == null || oreq == null || oreq.getWait() || (oreq == opp.lastAsked && opp.appliedTick >= 0);
            // Only when the other seat is not still thinking: that wait is its own deadline's business.
            long oppApplied = opp != null && oreq != null && !oreq.getWait() && oreq == opp.lastAsked ? opp.appliedTick : -1;
            if (oppDone && !req.getWait() && Stall.stalled(tick, seat.appliedTick, oppApplied)) {
                logStallState(seat, req, opp, oreq);
                if (Stall.exhausted(seat.stallFallbacks)) {
                    ScblBridge.LOG.error("[scbl] {} {} rejected {} stall fallbacks in a row, ending the match",
                            id, seat.getShowdownId(), seat.stallFallbacks);
                    abort("stalled");
                    return;
                }
                seat.stallFallbacks++;
                ScblBridge.LOG.warn("[scbl] fallback {} request not accepted (rejected choice: {})",
                        seat.getShowdownId(), seat.lastChoice);
                try {
                    seat.appliedTick = tick;
                    seat.lastChoice = "random (stall fallback)";
                    reportFallback(seat, "request not accepted");
                    seat.lastResponses = randomResponses(seat, req);
                    seat.setActionResponses(seat.lastResponses);
                } catch (RuntimeException e) {
                    ScblBridge.LOG.error("[scbl] stall fallback failed for {}: {}", seat.getShowdownId(), e.toString());
                }
            }
            return;
        }
        seat.appliedTick = -1;
        seat.stallFallbacks = 0;
        seat.lastResponses = null;
        seat.lastAsked = req;
        lastProgressTick = tick;
        if (req.getWait()) return;
        seat.setMustChoose(true); // makes Cobblemon wait for this seat before sending choices
        Seat other = seats[0] == seat ? seats[1] : seats[0];
        JsonObject body;
        try {
            Map<String, String> names = new HashMap<>();
            List<BattleActor> actors = new ArrayList<>();
            for (Seat s : seats) if (s != null) actors.add(s);
            if (human != null) actors.add(human);
            for (BattleActor s : actors) for (BattlePokemon bp : s.getPokemonList())
                names.put(bp.getUuid().toString(), bp.getOriginalPokemon().getSpecies().getName());
            List<String> lines = new ArrayList<>();
            for (String m : battle.getShowdownMessages()) lines.addAll(List.of(m.split("\n")));
            JsonArray log = new JsonArray();
            for (String l : Choices.publicLog(lines, seat.getShowdownId())) log.add(Choices.rewriteIds(l, names));
            body = new JsonObject();
            body.addProperty("match_id", id);
            body.addProperty("model", seat.modelId);
            body.addProperty("opponent_model", other == null ? "player" : other.modelId);
            body.addProperty("seat", seat.getShowdownId());
            body.addProperty("turn", battle.getTurn());
            body.addProperty("deadline_ms", deadlineMs);
            body.add("request", JsonParser.parseString(
                    Choices.rewriteIds(BattleRegistry.INSTANCE.getGson().toJson(req), names)));
            body.add("log", log);
            addFacts(body, log);
        } catch (RuntimeException e) {
            applyReply(seat, req, null, e); // could not even build the question: move on at once
            return;
        }
        // The HTTP call is async; the reply is applied on the server thread, never inside choose().
        seat.inFlight = brain.decide(body);
        seat.inFlight.whenComplete((reply, err) -> server.execute(() -> applyReply(seat, req, reply, err)));
    }

    /** MOD-47: type, category and power of the seat's own moves and of moves in the public log, and species types likewise. */
    private static void addFacts(JsonObject body, JsonArray log) {
        List<String> moveIds = new ArrayList<>(), species = new ArrayList<>(), lines = new ArrayList<>();
        JsonArray team = body.getAsJsonObject("request").has("side")
                ? body.getAsJsonObject("request").getAsJsonObject("side").getAsJsonArray("pokemon") : new JsonArray();
        for (var e : team) {
            JsonObject mon = e.getAsJsonObject();
            if (mon.has("details")) species.add(mon.get("details").getAsString().split(",", 2)[0].trim());
            if (mon.has("moves")) for (var m : mon.getAsJsonArray("moves")) moveIds.add(m.getAsString());
        }
        for (var l : log) lines.add(l.getAsString());
        JsonObject facts = Facts.build(new CobblemonRegistry(), moveIds, species, lines);
        facts.entrySet().forEach(en -> body.add(en.getKey(), en.getValue()));
    }

    /** One line with the state of both seats, logged each time a stall fallback is about to fire (MOD-41). */
    private void logStallState(Seat seat, ShowdownActionRequest req, Seat opp, ShowdownActionRequest oreq) {
        ScblBridge.LOG.warn("[scbl] stall state {} turn={} tick={} ended={} fallbacksSent={} {} {}", id, turn(), tick,
                battle.getEnded(), seat.stallFallbacks, seatState(seat, req), opp == null ? "opp=none" : seatState(opp, oreq));
    }

    private String seatState(Seat s, ShowdownActionRequest r) {
        return s.getShowdownId() + "{request=" + (r != null) + " wait=" + (r != null && r.getWait())
                + " isLastAsked=" + (r != null && r == s.lastAsked) + " appliedTick=" + s.appliedTick
                + " mustChoose=" + s.getMustChoose() + " lastChoice=" + s.lastChoice + "}";
    }

    private void applyReply(Seat seat, ShowdownActionRequest asked, JsonObject reply, Throwable err) {
        if (finished || battle.getEnded() || seat.getRequest() != asked) return; // the request changed: drop
        String reason = null;
        List<ShowdownActionResponse> responses = null;
        seat.lastChoice = null;
        if (err != null) {
            reason = rootName(err);
        } else {
            try {
                String choice = reply.has("choice") && !reply.get("choice").isJsonNull()
                        ? reply.get("choice").getAsString() : null;
                seat.lastChoice = choice;
                var parsed = Choices.parse(choice);
                if (parsed.isEmpty()) {
                    reason = "unparseable choice";
                } else {
                    boolean[] first = {true};
                    responses = asked.iterate(seat.getActivePokemon(), (active, moveset, forceSwitch) -> {
                        if (!first[0]) return fixSwitch(asked, RANDOM.choose(active, battle, active.getSide(), moveset, forceSwitch));
                        first[0] = false;
                        return convert(asked, active, moveset, forceSwitch, parsed.get());
                    });
                }
            } catch (RuntimeException e) {
                reason = "illegal choice: " + e.getMessage();
                responses = null;
            }
        }
        if (responses == null) {
            ScblBridge.LOG.warn("[scbl] fallback {} {}", seat.getShowdownId(), reason);
            seat.lastChoice = "random (" + reason + ")";
            reportFallback(seat, reason);
            try {
                responses = randomResponses(seat, asked);
            } catch (RuntimeException e) {
                ScblBridge.LOG.error("[scbl] fallback failed for {}: {}", seat.getShowdownId(), e.toString());
                seat.lastAsked = null; // ask again next tick rather than stall the match
                return;
            }
        }
        seat.appliedTick = tick;
        seat.lastResponses = responses;
        if (human != null) ScblBridge.LOG.info(Stall.npcAppliedLine(id, seat.getShowdownId(), battle.getTurn()));
        seat.setActionResponses(responses);
    }

    /** Fire and forget: the brain writes it into the match's jsonl. Never blocks the server thread. */
    private void reportFallback(Seat seat, String why) {
        JsonObject body = new JsonObject();
        body.addProperty("match_id", id);
        body.addProperty("seat", seat.getShowdownId());
        body.addProperty("turn", battle.getTurn());
        body.addProperty("reason", why);
        brain.fallback(body).exceptionally(e -> {
            ScblBridge.LOG.warn("[scbl] fallback report not delivered: {}", rootName(e));
            return null;
        });
    }

    private List<ShowdownActionResponse> randomResponses(Seat seat, ShowdownActionRequest asked) {
        return asked.iterate(seat.getActivePokemon(),
                (active, moveset, forceSwitch) -> fixSwitch(asked, RANDOM.choose(active, battle, active.getSide(), moveset, forceSwitch)));
    }

    /** Cobblemon's random AI answers a switch by uuid, which it numbers in the wrong order; renumber it from the request. */
    private static ShowdownActionResponse fixSwitch(ShowdownActionRequest req, ShowdownActionResponse r) {
        if (r instanceof com.cobblemon.mod.common.battles.SwitchActionResponse sw) {
            List<ShowdownPokemon> party = req.getSide().getPokemon();
            for (int i = 0; i < party.size(); i++) {
                if (sw.getNewPokemonId().equals(party.get(i).getUuid())) return new IndexedSwitch(i + 1);
            }
        }
        return r;
    }

    /** Re-checks the choice against the current request, then converts it. Throws if it is not legal. */
    private ShowdownActionResponse convert(ShowdownActionRequest req, ActiveBattlePokemon active, ShowdownMoveset moveset,
                                           boolean forceSwitch, Choices.Choice c) {
        if (c.kind().equals("move")) {
            if (forceSwitch || moveset == null) throw new IllegalStateException("move not allowed now");
            List<InBattleMove> moves = moveset.getMoves();
            if (c.index() > moves.size()) throw new IllegalStateException("no move " + c.index());
            InBattleMove m = moves.get(c.index() - 1);
            if (m.getDisabled()) throw new IllegalStateException("move disabled");
            if (m.getPp() <= 0 && !"struggle".equals(m.getId())) throw new IllegalStateException("move out of PP");
            MoveTarget t = m.getTarget();
            String targetPnx = null;
            if (t == MoveTarget.normal || t == MoveTarget.any || t == MoveTarget.adjacentFoe) {
                Targetable opp = active.getOppositeOpponent();
                targetPnx = opp == null ? null : opp.getPNX();
            }
            return new MoveActionResponse(m.getId(), targetPnx, null); // no gimmick, ever
        }
        List<ShowdownPokemon> party = req.getSide().getPokemon();
        if (c.index() > party.size()) throw new IllegalStateException("no pokemon " + c.index());
        ShowdownPokemon p = party.get(c.index() - 1);
        if (p.getActive()) throw new IllegalStateException("already active");
        if (p.getCondition() == null || p.getCondition().endsWith(" fnt")) throw new IllegalStateException("fainted");
        if (!forceSwitch && moveset != null && moveset.getTrapped()) throw new IllegalStateException("trapped");
        if (p.getUuid() == null) throw new IllegalStateException("no uuid");
        return new IndexedSwitch(c.index()); // the index the brain was shown, in Showdown's order
    }

    private static String rootName(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) t = t.getCause();
        return t.getClass().getSimpleName();
    }

    // ---- end ----

    /** Called by BATTLE_VICTORY / BATTLE_FLED, the tick check, /scbl stop and the timeout. */
    void finish(BattleActor winnerActor, String why) {
        if (finished) return;
        finished = true;
        reason = why;
        Seat w = winnerActor == null ? null : seatOf(winnerActor);
        boolean humanWon = winnerActor != null && winnerActor == human;
        // A player's win is p2 (the human side in a challenge), never "none".
        winner = w != null ? w.getShowdownId() : humanWon ? "p2" : "none";
        endAtTick = tick + DESPAWN_TICKS;
        double secs = (System.nanoTime() - startNanos) / 1e9;
        ScblBridge.LOG.info("[scbl] {} winner={} turns={}", id, winner, turn());
        String p1Name = seats[0] == null ? null : seats[0].modelId;
        String p2Name = seats[1] != null ? seats[1].modelId : human == null ? null : human.getName().getString();
        JsonObject body = ResultInfo.body(id, winner, p1Name, p2Name, why, turn(), Math.round(secs));
        brain.result(body).exceptionally(e -> {
            ScblBridge.LOG.warn("[scbl] result not delivered: {}", rootName(e));
            return null;
        });
    }

    private void tellHuman(String text) {
        try {
            if (human instanceof com.cobblemon.mod.common.api.battles.model.actor.EntityBackedBattleActor<?> e
                    && e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)
                p.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
        } catch (RuntimeException e) {
            ScblBridge.LOG.warn("[scbl] {} could not tell the player: {}", id, e.toString());
        }
    }

    /** /scbl stop and the safety timeout. */
    void abort(String why) {
        if (finished) return;
        if (human != null) tellHuman("The challenge " + id + " was abandoned (" + why + ") and has been ended.");
        try {
            battle.end();
        } catch (RuntimeException e) {
            ScblBridge.LOG.warn("[scbl] {} battle.end failed: {}", id, e.toString());
        }
        finish(null, why);
    }

    /** Removes the NPCs and any of their Pokémon entities, unforces the chunks, unregisters the match. */
    void cleanup() {
        // Cobblemon's end() does not empty the spectator set; do it here so nothing is left behind (invariant 4).
        if (battle != null) Spectators.clearAll(battle.getSpectators());
        for (Seat s : seats) {
            if (s == null) continue;
            for (BattlePokemon bp : s.getPokemonList()) {
                var e = bp.getEntity();
                if (e != null) e.discard();
            }
            if (s.getNpc() != null) s.getNpc().discard();
        }
        setAllForced(chunks, level::setChunkForced, false);
        ScblBridge.MATCHES.remove(id);
        if (challenger != null) ScblBridge.policy.end(challenger);
    }
}
