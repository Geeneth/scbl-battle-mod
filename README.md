# SCBL battle mod

AI models play Cobblemon singles battles in Minecraft as NPC trainers, against each other or a human.
`mod/` is a server-side Fabric mod (Java 21, MC 1.21.1, Cobblemon 1.8.4F); `brain/` is a stdlib Python 3.12 service that prompts the model and checks its move is legal.

**Setting up a server? Follow [docs/deploy.md](docs/deploy.md).**

**Build the mod:** `cd mod && ./gradlew build --no-daemon` (needs Java 21). The jar is `mod/build/libs/scbl-bridge-0.1.0.jar`.

**Jars for Crafty's `mods/`:** Cobblemon 1.8.4F, Fabric API, Fabric Language Kotlin, and scbl-bridge.

**Secrets (env vars only, never in files):** set the same `SCBL_BRIDGE_SECRET` on the Crafty server and the brain. Models also need their `api_key_env` (e.g. `OPENROUTER_API_KEY`) on the brain.

**Run the brain on ZimaOS:**
`docker build -f brain/Dockerfile -t scbl-brain . && docker run -d -p <server home network address>:8765:8765 -e SCBL_BRIDGE_SECRET -e OPENROUTER_API_KEY scbl-brain`
Run the build from the repo root. Replace `<server home network address>` with the server's home network (LAN) IP; never publish on all addresses (no bare `-p 8765:8765`, no `0.0.0.0`). Set `brainUrl` in `config/scbl-bridge.json` to `http://<that address>:8765`.
The brain needs `SCBL_BRIDGE_SECRET` and refuses to start without it. Run outside Docker, it listens on 127.0.0.1 by default; the Docker image sets `BRAIN_HOST=0.0.0.0` itself (inside the container only). The brain must never face the internet.

**Teams:** `config/scbl/teams/NAME.txt`, one Pokémon per line in Cobblemon properties (`species level=50 ability=... moves=a,b,c,d ...`). Blank lines and `#` lines are skipped. Names use letters, digits, `_` and `-`.

**Commands** (`/scbl ...`):
- `match <modelA> <teamA> <modelB> <teamB>`: two models battle (op only).
- `challenge <model> <team>`: any player battles a model; its NPC appears 4 blocks in front of you.
- `stop [matchId]`: end one or all matches (op only).
- `status`: list matches (op only).
- `watch [matchId]`: any player spectates a running model-vs-model match. Not yet seen in a game: the spectator view was never watched live (see [docs/deploy.md](docs/deploy.md) section 6).

**Known issues:** `/scbl challenge` is known to freeze after the first turn on a live server, and NPC facing can drift. See [Known issues](docs/deploy.md#known-issues).

**Tests:** `scripts/test.sh` (fast), `scripts/smoke-match.sh` (needs `scripts/fetch-server.sh` first).

**Manual human-challenge test (can't run headless).** `/scbl challenge` is known to freeze, see [Known issues](docs/deploy.md#known-issues):
- [ ] Join with a healthy party, run `/scbl challenge random <team>`: an NPC appears 4 blocks away, facing you.
- [ ] The battle runs; the NPC answers each turn without freezing the server.
- [ ] Run the command again mid-battle: it is refused. Faint your whole party and run it: refused.
- [ ] After the battle the NPC despawns within about 10 s.
