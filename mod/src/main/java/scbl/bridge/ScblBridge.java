package scbl.bridge;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class ScblBridge implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("scbl");
    /** Running matches by id. Touched only on the server thread. */
    public static final Map<String, Match> MATCHES = new LinkedHashMap<>();

    /** config/scbl-bridge.json */
    static final class Config {
        String brainUrl = "http://127.0.0.1:8765";
        Arena arena = new Arena();
        int deadlineMs = BrainClient.DEFAULT_DEADLINE_MS;
        /** Test-only override of the mod's wait for the brain; missing means deadlineMs + 15 s. */
        Integer brainTimeoutMs;

        java.time.Duration brainTimeout() {
            return brainTimeoutMs != null ? java.time.Duration.ofMillis(Math.max(1000, brainTimeoutMs))
                    : BrainClient.timeoutFor(deadlineMs);
        }
        /** Models non-op players may challenge with; null (missing) means the default. */
        List<String> playerModels;
        /** Seconds a non-op player waits between challenges; null (missing) means the default. */
        Integer challengeCooldownSeconds;

        static final class Arena {
            String dimension = "minecraft:overworld";
            int x = 0;
            int y = -60;
            int z = 0;
        }
    }

    static Config config = new Config();
    static BrainClient brain;
    static ChallengePolicy policy = new ChallengePolicy(null, null);

    @Override
    public void onInitialize() {
        config = loadConfig();
        brain = new BrainClient(config.brainUrl, config.brainTimeout());
        policy = new ChallengePolicy(config.playerModels, config.challengeCooldownSeconds);
        CommandRegistrationCallback.EVENT.register((dispatcher, reg, env) -> dispatcher.register(
                Commands.literal("scbl")
                        .then(Commands.literal("challenge")
                                .then(Commands.argument("model", StringArgumentType.word())
                                        .then(Commands.argument("team", StringArgumentType.word())
                                                .executes(ctx -> challenge(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "model"),
                                                        StringArgumentType.getString(ctx, "team"))))))
                        .then(Commands.literal("match").requires(src -> src.hasPermission(2))
                                .then(Commands.argument("modelA", StringArgumentType.word())
                                        .then(Commands.argument("teamA", StringArgumentType.word())
                                                .then(Commands.argument("modelB", StringArgumentType.word())
                                                        .then(Commands.argument("teamB", StringArgumentType.word())
                                                                .executes(ctx -> startMatch(ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "modelA"),
                                                                        StringArgumentType.getString(ctx, "teamA"),
                                                                        StringArgumentType.getString(ctx, "modelB"),
                                                                        StringArgumentType.getString(ctx, "teamB"))))))))
                        .then(Commands.literal("stop").requires(src -> src.hasPermission(2))
                                .executes(ctx -> stop(ctx.getSource(), null))
                                .then(Commands.argument("matchId", StringArgumentType.greedyString())
                                        .executes(ctx -> stop(ctx.getSource(), StringArgumentType.getString(ctx, "matchId")))))
                        .then(Commands.literal("watch")
                                .executes(ctx -> watch(ctx.getSource(), null))
                                .then(Commands.argument("matchId", StringArgumentType.greedyString())
                                        .executes(ctx -> watch(ctx.getSource(), StringArgumentType.getString(ctx, "matchId")))))
                        .then(Commands.literal("status").requires(src -> src.hasPermission(2)).executes(ctx -> status(ctx.getSource())))));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Match m : new ArrayList<>(MATCHES.values())) {
                try {
                    m.tick();
                } catch (RuntimeException e) {
                    LOG.error("[scbl] {} tick failed: {}", m.id, e.toString());
                }
            }
        });

        CobblemonEvents.BATTLE_VICTORY.subscribe(e -> {
            for (Match m : new ArrayList<>(MATCHES.values()))
                if (m.battle == e.getBattle()) m.finish(e.getWinners().isEmpty() ? null : e.getWinners().get(0), "victory");
        });
        CobblemonEvents.BATTLE_FLED.subscribe(e -> {
            for (Match m : new ArrayList<>(MATCHES.values()))
                if (m.battle == e.getBattle()) m.finish(null, "fled");
        });

        // scripts/smoke-match.sh waits for this exact line
        LOG.info("[scbl] bridge loaded");
    }

    // ---- config and teams ----

    static Config loadConfig() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("scbl-bridge.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) return gson.fromJson(Files.readString(file), Config.class);
            Files.createDirectories(file.getParent());
            Files.writeString(file, gson.toJson(new Config()));
        } catch (IOException | RuntimeException e) {
            LOG.warn("[scbl] could not read {}: {}; using defaults", file, e.toString());
        }
        return new Config();
    }

    private static final Pattern TEAM_NAME = Pattern.compile("[A-Za-z0-9_-]+");

    /** Reads config/scbl/teams/NAME.txt: one Pokémon per line (Cobblemon properties), blank and # lines skipped. */
    public static List<BattlePokemon> loadTeam(String name) {
        return loadTeam(name, true);
    }

    /** {@code op} decides whether a missing-file error shows the path (see ChallengePolicy). */
    public static List<BattlePokemon> loadTeam(String name, boolean op) {
        if (!TEAM_NAME.matcher(name).matches()) throw new IllegalArgumentException("bad team name '" + name + "'");
        Path file = FabricLoader.getInstance().getConfigDir().resolve("scbl/teams/" + name + ".txt");
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    ChallengePolicy.teamMissingMessage(op, "config/scbl/teams/" + name + ".txt"));
        }
        List<BattlePokemon> team = new ArrayList<>();
        for (String line : lines) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            team.add(BattlePokemon.Companion.safeCopyOf(PokemonProperties.Companion.parse(line).create()));
        }
        if (team.isEmpty()) throw new IllegalArgumentException("team '" + name + "' is empty");
        return team;
    }

    // ---- commands ----

    private static int fail(CommandSourceStack src, String msg) {
        src.sendFailure(Component.literal(msg));
        return 0;
    }

    private static void say(CommandSourceStack src, String msg) {
        src.sendSuccess(() -> Component.literal(msg), false);
    }

    private static int startMatch(CommandSourceStack src, String modelA, String teamA, String modelB, String teamB) {
        MinecraftServer server = src.getServer();
        List<BattlePokemon> a, b;
        try {
            a = loadTeam(teamA);
            b = loadTeam(teamB);
        } catch (RuntimeException e) {
            return fail(src, e.getMessage());
        }
        ServerLevel level;
        Vec3 center;
        Challenge.SeatPlacement placement;
        if (src.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) {
            level = p.serverLevel();
            center = p.position();
            placement = Challenge.playerMatch(center.x, center.z, p.getYRot());
        } else {
            level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(config.arena.dimension)));
            if (level == null) return fail(src, "unknown arena dimension " + config.arena.dimension);
            center = new Vec3(config.arena.x + 0.5, config.arena.y, config.arena.z + 0.5);
            placement = Challenge.consoleMatch(center.x, center.z);
        }
        final ServerLevel arenaLevel = level;
        final Vec3 arena = center;
        final Challenge.SeatPlacement place = placement;
        brain.health().whenComplete((models, err) -> server.execute(() -> {
            if (err != null) {
                fail(src, "brain unreachable: " + err.getClass().getSimpleName()
                        + (err.getCause() != null ? " (" + err.getCause().getClass().getSimpleName() + ")" : "")
                        + (err.getMessage() != null && err.getMessage().contains("SCBL_BRIDGE_SECRET") ? " " + err.getMessage() : ""));
                return;
            }
            for (String m : List.of(modelA, modelB))
                if (!models.containsKey(m)) {
                    fail(src, ChallengePolicy.unknownModelMessage(true, m, models.keySet()));
                    return;
                }
            for (ChunkPos c : Match.chunksFor(arena, place))
                for (Match m : MATCHES.values())
                    if (m.level == arenaLevel && m.chunks.contains(c)) {
                        fail(src, "arena chunk " + c + " is in use by match " + m.id);
                        return;
                    }
            String id = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss"))
                    + "_" + modelA + "-vs-" + modelB;
            try {
                Match.start(server, arenaLevel, arena, place, id, brain, config.deadlineMs, modelA, a, modelB, b);
                say(src, "started " + id);
            } catch (RuntimeException e) {
                fail(src, "could not start: " + e.getMessage());
            }
        }));
        return 1;
    }

    private static int challenge(CommandSourceStack src, String model, String teamName) {
        if (!(src.getEntity() instanceof net.minecraft.server.level.ServerPlayer player))
            return fail(src, "only a player can use /scbl challenge");
        var party = Cobblemon.INSTANCE.getStorage().getParty(player);
        List<BattlePokemon> mine = party.toBattleTeam();
        var refusal = Challenge.refusal(BattleRegistry.getBattleByParticipatingPlayer(player) != null, mine.size());
        if (refusal.isPresent()) return fail(src, "cannot challenge: " + refusal.get());
        // Limits are checked before anything goes to the brain.
        final boolean op = src.hasPermission(2);
        final String who = player.getUUID().toString();
        var modelNo = policy.modelRefusal(op, model);
        if (modelNo.isPresent()) return fail(src, "cannot challenge: " + modelNo.get());
        var limitNo = policy.limitRefusal(op, who, System.currentTimeMillis());
        if (limitNo.isPresent()) return fail(src, "cannot challenge: " + limitNo.get());
        List<BattlePokemon> theirs;
        try {
            theirs = loadTeam(teamName, op);
        } catch (RuntimeException e) {
            return fail(src, e.getMessage());
        }
        if (!op) policy.begin(who, System.currentTimeMillis());
        MinecraftServer server = src.getServer();
        ServerLevel level = player.serverLevel();
        Vec3 pos = player.position();
        float yaw = player.getYRot();
        brain.health().whenComplete((models, err) -> server.execute(() -> {
            if (err != null) {
                policy.cancel(who);
                fail(src, "brain unreachable: " + err.getClass().getSimpleName());
                return;
            }
            if (!models.containsKey(model)) {
                policy.cancel(who);
                fail(src, ChallengePolicy.unknownModelMessage(op, model, models.keySet()));
                return;
            }
            // Things may have changed while we waited for the brain.
            var again = Challenge.refusal(BattleRegistry.getBattleByParticipatingPlayer(player) != null,
                    Cobblemon.INSTANCE.getStorage().getParty(player).toBattleTeam().size());
            if (again.isPresent()) {
                policy.cancel(who);
                fail(src, "cannot challenge: " + again.get());
                return;
            }
            double[] spot = Challenge.seatSpot(pos.x, pos.z, yaw);
            Vec3 seatPos = new Vec3(spot[0], pos.y, spot[1]);
            for (ChunkPos c : List.of(Match.chunkOf(pos), Match.chunkOf(seatPos)))
                for (Match m : MATCHES.values())
                    if (m.level == level && m.chunks.contains(c)) {
                        policy.cancel(who);
                        fail(src, "this spot is in use by match " + m.id);
                        return;
                    }
            String id = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss"))
                    + "_" + model + "-vs-" + player.getGameProfile().getName();
            try {
                var human = new PlayerBattleActor(player.getUUID(),
                        Cobblemon.INSTANCE.getStorage().getParty(player).toBattleTeam());
                Match.startChallenge(server, level, pos, yaw, id, brain, config.deadlineMs, model, theirs, human)
                        .challenger = who;
                say(src, "started " + id);
            } catch (RuntimeException e) {
                policy.cancel(who);
                fail(src, "could not start: " + e.getMessage());
            }
        }));
        return 1;
    }

    /** Where skin PNGs live: config/scbl/skins in the server folder. */
    static Path skinsDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("scbl/skins");
    }

    private static int stop(CommandSourceStack src, String matchId) {
        List<Match> targets = new ArrayList<>();
        if (matchId == null) targets.addAll(MATCHES.values());
        else if (MATCHES.containsKey(matchId)) targets.add(MATCHES.get(matchId));
        else return fail(src, "no running match " + matchId);
        for (Match m : targets) {
            m.abort("aborted");
            say(src, "stopped " + m.id);
        }
        return targets.size();
    }

    /**
     * Any player may watch. The only thing done to the battle is Cobblemon's own spectator route (what
     * SpectateBattleHandler.spectateBattle does): add the player's UUID to PokemonBattle.getSpectators() and send them
     * BattleInitializePacket(battle, null) plus the chat log. A spectator is only a UUID in that set; it is not an
     * actor, so it has no request, cannot choose, flee or end the battle, and the set goes away with the battle.
     */
    private static int watch(CommandSourceStack src, String matchId) {
        if (!(src.getEntity() instanceof net.minecraft.server.level.ServerPlayer player))
            return fail(src, "only a player can use /scbl watch");
        List<String> running = new ArrayList<>();
        for (Match m : MATCHES.values())
            if (!m.finished && m.human == null && m.battle != null) running.add(m.id);
        var outcome = Watch.choose(BattleRegistry.getBattleByParticipatingPlayer(player) != null, matchId, running);
        if (outcome.kind() != Watch.Kind.WATCH) return fail(src, outcome.message());
        Match m = MATCHES.get(outcome.id());
        if (Spectators.add(m.battle.getSpectators(), player.getUUID(), m.finished) == Spectators.Add.MATCH_FINISHED)
            return fail(src, "match " + m.id + " has ended");
        com.cobblemon.mod.common.CobblemonNetwork.INSTANCE.sendPacket(player,
                new com.cobblemon.mod.common.net.messages.client.battle.BattleInitializePacket(m.battle, null));
        com.cobblemon.mod.common.CobblemonNetwork.INSTANCE.sendPacket(player,
                new com.cobblemon.mod.common.net.messages.client.battle.BattleMessagePacket(m.battle.getChatLog()));
        say(src, outcome.message());
        return 1;
    }

    private static int status(CommandSourceStack src) {
        if (MATCHES.isEmpty()) {
            say(src, "no matches");
            return 0;
        }
        for (Match m : MATCHES.values())
            say(src, m.id + " turn=" + m.turn() + (m.finished ? " ended winner=" + m.winner + " (" + m.reason + ")" : " running"));
        return MATCHES.size();
    }
}
