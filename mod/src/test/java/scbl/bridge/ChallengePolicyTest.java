package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChallengePolicyTest {
    private static ChallengePolicy defaults() {
        return new ChallengePolicy(null, null);
    }

    @Test
    void nonOpMayUseDeepseekFlashLowOnly() {
        assertEquals(List.of("deepseek-flash-low"), ChallengePolicy.DEFAULT_PLAYER_MODELS);
        assertTrue(defaults().modelRefusal(false, "deepseek-flash-low").isEmpty());
        assertEquals(ChallengePolicy.MODEL_NOT_ALLOWED, defaults().modelRefusal(false, "deepseek-flash").orElseThrow());
        assertTrue(defaults().modelRefusal(false, "random").isPresent());
    }

    @Test
    void opMayUseDeepseekFlashToo() {
        assertTrue(defaults().modelRefusal(true, "deepseek-flash").isEmpty());
    }

    /** The original bug: any player could pick any model, including paid ones. */
    @Test
    void nonOpAskingForAnotherModelIsRefused() {
        assertEquals(ChallengePolicy.MODEL_NOT_ALLOWED, defaults().modelRefusal(false, "claude-sonnet").orElseThrow());
    }

    @Test
    void opMayUseAnyModel() {
        assertTrue(defaults().modelRefusal(true, "claude-sonnet").isEmpty());
    }

    @Test
    void configuredAllowlistReplacesDefault() {
        var p = new ChallengePolicy(List.of("random"), 10);
        assertTrue(p.modelRefusal(false, "random").isEmpty());
        assertTrue(p.modelRefusal(false, "deepseek-flash").isPresent());
    }

    @Test
    void cooldownRefusesWithTimeLeftThenAllows() {
        var p = defaults();
        assertTrue(p.limitRefusal(false, "a", 0).isEmpty());
        p.begin("a", 0);
        p.end("a");
        assertEquals("you must wait 240 s before your next challenge", p.limitRefusal(false, "a", 60_000).orElseThrow());
        assertEquals("you must wait 1 s before your next challenge", p.limitRefusal(false, "a", 299_001).orElseThrow());
        assertTrue(p.limitRefusal(false, "a", 300_000).isEmpty());
    }

    @Test
    void secondChallengeWhileFirstRunsIsRefused() {
        var p = new ChallengePolicy(null, 0);
        p.begin("a", 0);
        assertEquals(ChallengePolicy.ALREADY_ACTIVE, p.limitRefusal(false, "a", 1_000_000).orElseThrow());
        p.end("a");
        assertTrue(p.limitRefusal(false, "a", 1_000_000).isEmpty());
    }

    @Test
    void limitsArePerPlayer() {
        var p = defaults();
        p.begin("a", 0);
        assertTrue(p.limitRefusal(false, "b", 1).isEmpty());
    }

    @Test
    void opsSkipCooldownAndActiveLimit() {
        var p = defaults();
        p.begin("op", 0);
        assertTrue(p.limitRefusal(true, "op", 1).isEmpty());
    }

    @Test
    void cancelFreesSlotAndCooldown() {
        var p = defaults();
        p.begin("a", 0);
        p.cancel("a");
        assertTrue(p.limitRefusal(false, "a", 1).isEmpty());
    }

    @Test
    void missingConfigSettingsUseDefaults() {
        var p = new ChallengePolicy(null, null);
        assertTrue(p.modelRefusal(false, "deepseek-flash-low").isEmpty());
        p.begin("a", 0);
        p.end("a");
        assertTrue(p.limitRefusal(false, "a", 299_999).isPresent());
        assertTrue(p.limitRefusal(false, "a", 300_000).isEmpty());
    }

    /** The original bug: a player saw every brain model id. */
    @Test
    void nonOpUnknownModelShowsNoIds() {
        String m = ChallengePolicy.unknownModelMessage(false, "nosuch", List.of("claude-sonnet", "gpt-sol"));
        assertFalse(m.contains("claude-sonnet"));
        assertFalse(m.contains("gpt-sol"));
    }

    @Test
    void opUnknownModelSeesFullList() {
        String m = ChallengePolicy.unknownModelMessage(true, "nosuch", List.of("claude-sonnet", "gpt-sol"));
        assertTrue(m.contains("claude-sonnet") && m.contains("gpt-sol"));
    }

    @Test
    void nonOpMissingTeamShowsNoPath() {
        String m = ChallengePolicy.teamMissingMessage(false, "config/scbl/teams/x.txt");
        assertFalse(m.contains("config"));
        assertFalse(m.contains(".txt"));
    }

    @Test
    void opMissingTeamSeesPath() {
        assertTrue(ChallengePolicy.teamMissingMessage(true, "config/scbl/teams/x.txt").contains("config/scbl/teams/x.txt"));
    }
}
