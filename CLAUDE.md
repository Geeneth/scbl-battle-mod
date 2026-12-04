# SCBL battle mod

AI models play Cobblemon singles battles in Minecraft as NPC trainers, against each other or a player.
A server-side Fabric mod (`mod/`, Java 21) owns the battle and asks a stdlib-only Python brain (`brain/`, Python 3.12+) for each move over HTTP; the brain prompts any OpenRouter model and checks the reply is legal.

Read before working:
- `docs/invariants.md`: the rules no change may break.
- The spec and plan: `/context/2026-11-25-battle-bridge-design.md` and `/context/2026-11-25-battle-bridge-plan.md` in the night worker. Spike reference code (proved the Cobblemon API works) is in `/context/spike/`.
- Your Notion ticket. Its acceptance criteria are the definition of done.

## Commands

| What | Command |
|---|---|
| All fast tests (what CI runs) | `scripts/test.sh` |
| Mod build + JUnit only | `cd mod && ./gradlew build test --no-daemon` |
| One brain test file | `python3 brain/test_battle.py` (prints `ok`) |
| Download the test server | `scripts/fetch-server.sh` (into `.server/`, gitignored) |
| Smoke match | `scripts/smoke-match.sh` (exit 0 = pass, log in `.server/smoke.log`) |

- The test server needs Java 21 exactly; Cobblemon refuses newer. If `java -version` isn't 21, set `JAVA_HOME` to a JDK 21.
- Always pass `--no-daemon` to Gradle. The night worker has 6 GB; the test server takes 3 GB.
- The smoke script stops its own server. If you start `java` or `brain.py` yourself, stop it before you finish.

## Layout

- `mod/`: Fabric mod `scbl_bridge`, package `scbl.bridge`. Cobblemon is compile-only from Maven and is never committed.
- `brain/`: Python stdlib only. Tests are plain `test_*.py` files with asserts and a `__main__` that prints `ok`.
- `tests/locked/`: tests that pin the invariants (`brain/` for Python, `java/` for JUnit). Protected, see below.
- `scripts/`: test, fetch and smoke scripts.

## Hard rules

- **Secrets come only from env vars:** `SCBL_BRIDGE_SECRET` and each model's `api_key_env` (e.g. `OPENROUTER_API_KEY`). Never put a secret in code, config, tests, logs, commits, PRs or Notion.
- **Night runs use the `random` model only.** Never call a paid model or need an API key in a test.
- **The brain is never exposed to the internet.** No port forwarding or tunnels. Test servers bind 127.0.0.1.
- **No new runtime dependencies.** Python: stdlib. Java: Fabric API, Cobblemon, Minecraft's bundled Gson. JUnit 5 is test-only.
- **Gen 9 singles only.** Never send Tera, Mega, Dynamax or Z moves.
- The four spike rules (seats are `NPCBattleActor`s; never answer inside `choose()`/`onChoiceRequested()`; drive choices off new non-`wait` requests with `setMustChoose(true)`; force-load the arena chunk) are mandatory.

## Git

- Branch from `develop` as `mod-<ticket number>-<short-slug>`. Open the PR into `develop`, titled `MOD-<n> | <what changed>`, with the ticket link in the body.
- One ticket per PR. Keep diffs small; don't reformat code you aren't changing.
- `docs/invariants.md` and existing files under `tests/locked/` can't be modified or deleted without the `locked-change-approved` label, which only Geeneth adds. Adding a new locked test is fine.
- `main` is release-only. Never push to `develop` or `main` directly.
