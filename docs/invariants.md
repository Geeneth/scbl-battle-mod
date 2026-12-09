# Invariants

These hold after every change. A change that needs to break one stops and asks Geeneth.
Each is pinned by tests in `tests/locked/`; the ticket that adds the code adds its locked test.

1. **Revealed-only information.** A model never sees the opponent's private `|split|` lines (exact HP), team sheet, or Pokémon that haven't been sent out. Its own side may see exact HP.
   Pinned by: mod `Choices.publicLog` test (MOD-13), brain `opponent_view` test (MOD-11).

2. **Every applied choice is legal.** The brain returns a legal choice, retrying once and then picking a random legal one. The mod re-checks legality against the current request before applying and falls back to a random legal move. No gimmicks (Tera, Mega, Dynamax, Z).
   Pinned by: brain `legal_options`/`parse_choice` and fallback tests (MOD-10, MOD-12), mod `Choices.parse` test (MOD-13).

3. **The server thread never waits on the brain or a model.** HTTP calls are async; replies are applied on the server thread only if the request they answer is still current. Nothing answers inside `choose()` or `onChoiceRequested()`.
   Pinned by: code review plus the smoke match (MOD-14).

4. **Every match ends.** If the brain is slow, down or wrong, the mod moves on its own within 105 s (model deadline 90 s + 15 s). The arena chunk stays force-loaded for the whole match. NPCs despawn 10 s after the end.
   Pinned by: the brain-killed failure drill in the smoke match (MOD-14).

5. **Secrets only from env vars.** `SCBL_BRIDGE_SECRET` and each model's `api_key_env`. Never in code, config, logs, prompts or Notion. The brain refuses to start without `SCBL_BRIDGE_SECRET` and answers 401 to any call without the bearer.
   Pinned by: brain auth test (MOD-12).

6. **The brain stays on the LAN, and night runs use only the random model.** No port forwarding, tunnels or public binding of the test server; no paid model calls in tests or night runs.
   Pinned by: code review.
