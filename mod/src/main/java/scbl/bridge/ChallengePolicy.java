package scbl.bridge;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Pure rules (no Minecraft types) for who may start /scbl challenge, with which model, and how often. */
public final class ChallengePolicy {
    public static final List<String> DEFAULT_PLAYER_MODELS = List.of("deepseek-flash-low");
    public static final int DEFAULT_COOLDOWN_SECONDS = 300;

    // All refusal texts live here.
    public static final String MODEL_NOT_ALLOWED = "that model is not available to players";
    public static final String ALREADY_ACTIVE = "you already have a challenge running";

    public static final String TEAM_NOT_FOUND = "that team was not found";

    /** Unknown-model text: ops see every model id the brain has, players see nothing. */
    public static String unknownModelMessage(boolean op, String model, java.util.Collection<String> brainModels) {
        if (!op) return MODEL_NOT_ALLOWED;
        return "unknown model '" + model + "'; the brain has: " + String.join(", ", brainModels);
    }

    /** Missing-team text: ops see the file path, players do not. */
    public static String teamMissingMessage(boolean op, String path) {
        return op ? "team file missing: " + path : TEAM_NOT_FOUND;
    }

    static String cooldownMessage(long secondsLeft) {
        return "you must wait " + secondsLeft + " s before your next challenge";
    }

    private final List<String> playerModels;
    private final long cooldownMs;
    private final Map<String, Long> lastStartMs = new HashMap<>();
    private final Set<String> active = new HashSet<>();

    /** Null settings (missing from config) use the defaults. */
    public ChallengePolicy(List<String> playerModels, Integer cooldownSeconds) {
        this.playerModels = playerModels == null ? DEFAULT_PLAYER_MODELS : List.copyOf(playerModels);
        this.cooldownMs = 1000L * Math.max(0, cooldownSeconds == null ? DEFAULT_COOLDOWN_SECONDS : cooldownSeconds);
    }

    /** Model check, done before any call to the brain. Ops may use any model. */
    public Optional<String> modelRefusal(boolean op, String model) {
        if (op || playerModels.contains(model)) return Optional.empty();
        return Optional.of(MODEL_NOT_ALLOWED);
    }

    /** Cooldown and one-active-challenge check. Ops are exempt from both. */
    public Optional<String> limitRefusal(boolean op, String player, long nowMs) {
        if (op) return Optional.empty();
        if (active.contains(player)) return Optional.of(ALREADY_ACTIVE);
        Long last = lastStartMs.get(player);
        if (last != null && nowMs - last < cooldownMs) {
            long left = (cooldownMs - (nowMs - last) + 999) / 1000;
            return Optional.of(cooldownMessage(left));
        }
        return Optional.empty();
    }

    /** Call when a challenge is accepted (before waiting for the brain). */
    public void begin(String player, long nowMs) {
        active.add(player);
        lastStartMs.put(player, nowMs);
    }

    /** The challenge ended normally: frees the active slot; the cooldown keeps running. */
    public void end(String player) {
        active.remove(player);
    }

    /** The challenge never started (refused later, brain down): frees the slot and the cooldown. */
    public void cancel(String player) {
        active.remove(player);
        lastStartMs.remove(player);
    }
}
