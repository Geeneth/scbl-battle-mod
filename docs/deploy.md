# Deploy guide

This guide puts the SCBL mod and the brain on a Minecraft server you run yourself.
The examples use Crafty on ZimaOS. Any Fabric server host works the same way.
Replace `YOUR_SERVER`, `YOUR_SECRET` and `192.0.2.10` with your own values.
`192.0.2.10` is a documentation address. It stands for your brain machine's LAN address.

**Safety rule: the brain must never face the internet.**
Do not forward its port. Do not use a tunnel. Allow only your home network (LAN) to reach it.

## 1. What you need

- Minecraft 1.21.1 with Fabric Loader.
- Java 21, exactly. Cobblemon refuses to start on Java 22 or newer.
  On a newer Java the server stops at start-up with this error:
  `Replace 'Java HotSpot(TM) 64-Bit Server VM' (java) 22 with version 21`
  Cobblemon needs Java 21 exactly. The fix is to start the server with a Java 21 install.
  Check with `java -version`. It must say 21.
- Python 3.12 or newer for the brain (the brain uses only the standard library). Or Docker.
- Four jars for the server's `mods` folder:

| Jar | Where it comes from |
|---|---|
| `scbl-bridge-0.1.0.jar` | Build it: `cd mod && ./gradlew build --no-daemon`. The jar is in `mod/build/libs/`. Do not use the `-sources` jar. |
| `Cobblemon-fabric-1.8.4+1.21.1.jar` | Modrinth: `https://cdn.modrinth.com/data/MdwFAVRL/versions/PdOzYHKU/Cobblemon-fabric-1.8.4%2B1.21.1.jar` |
| `fabric-api-0.116.18+1.21.1.jar` | Modrinth: `https://cdn.modrinth.com/data/P7dR8mSH/versions/5SwzqWUu/fabric-api-0.116.18%2B1.21.1.jar` |
| `fabric-language-kotlin-1.14.2+kotlin.2.4.21.jar` | Modrinth: `https://cdn.modrinth.com/data/Ha28R6CL/versions/SKW1BTL3/fabric-language-kotlin-1.14.2%2Bkotlin.2.4.21.jar` |

These are the same files `scripts/fetch-server.sh` downloads for the test server.
The script checks their sha1 sums. Read it if you want to verify your copies.

## 2. The secret

The mod and the brain share one secret. Both must have the same value.
The brain refuses to start without it. It answers 401 to any call that lacks it.

1. Make a secret: `openssl rand -hex 24`
1. Set it as the environment variable `SCBL_BRIDGE_SECRET` on the Minecraft server.
1. Set it as the environment variable `SCBL_BRIDGE_SECRET` on the brain.

Never write the secret into a file in git. Never put it in `scbl-bridge.json`.

### Crafty does not pass its environment to the server

Setting `SCBL_BRIDGE_SECRET` on the Crafty container is not enough.
Crafty does not hand its container's environment to the Minecraft server.
The mod then logs `brain unreachable: IllegalStateException SCBL_BRIDGE_SECRET is not set`.

The fix: open the server's Config tab. Put `env SCBL_BRIDGE_SECRET=YOUR_SECRET` in front of the Server Execution Command. For example:

```
env SCBL_BRIDGE_SECRET=YOUR_SECRET "/path/to/java-21/bin/java" -Xms2G -Xmx6G -jar fabric-server.jar nogui
```

What this means for safety: the secret now lives in Crafty's own settings.
Anyone who can open Crafty's web page can read it.
Keep Crafty's web page private. Do not forward its port and do not put it behind a tunnel.

## 3. The brain

### Environment variables

| Variable | Needed? | Default | Meaning |
|---|---|---|---|
| `SCBL_BRIDGE_SECRET` | Required | none | The shared secret. The brain exits without it. |
| `OPENROUTER_API_KEY` | Needed for every model in `brain/models.json` except `random` | none | The key the model calls use. Each model names its key variable in `api_key_env`. |
| `BRAIN_HOST` | Optional | `127.0.0.1` | Address the brain listens on. |
| `BRAIN_PORT` | Optional | `8765` | Port the brain listens on. |
| `BRAIN_MATCH_DIR` | Optional | `brain/matches` next to `brain.py` | Folder for the match logs. |

### Option A: plain Python

Use this when the brain and the Minecraft server run on the same machine.

```
export SCBL_BRIDGE_SECRET=YOUR_SECRET
export OPENROUTER_API_KEY=YOUR_OPENROUTER_KEY
nohup python3 brain/brain.py > brain.log 2>&1 &
```

`nohup` keeps it running after you close the terminal.
It does not restart the brain after a reboot. Use a service manager if you need that.
The brain prints `brain listening on 127.0.0.1:8765 with models ...` when it is ready.

### Option B: Docker

Use this when the brain and the Minecraft server are in different containers or machines.
The repo already has `brain/Dockerfile`. The README has a "Run the brain on ZimaOS" section with the same idea.

The `docker build`, `docker run` and health check commands below were run and worked on ZimaOS.
The other Docker commands in this guide (`docker logs`, the volume choice) were not run.

NOTE: Build the brain image from its own clone of the repo. Do not use a folder that another tool also uses. If that tool changes the branch, the image would change with it.

Build from the repo root:

```
docker build -f brain/Dockerfile -t scbl-brain .
```

First put the secret and the key in your shell without typing them on the command line.
`read -rs` hides what you type and keeps it out of your shell history:

```
read -rs SCBL_BRIDGE_SECRET; export SCBL_BRIDGE_SECRET
read -rs OPENROUTER_API_KEY; export OPENROUTER_API_KEY
```

Paste each value, then press Enter. Nothing shows on screen. Skip the second line if you only use `random`.

Run it. Replace `192.0.2.10` with the LAN address of the machine that runs Docker, and `/path/on/host/matches` with a folder you made:

```
docker run -d --name scbl-brain --restart unless-stopped \
  -p 192.0.2.10:8765:8765 \
  -v /path/on/host/matches:/data -e BRAIN_MATCH_DIR=/data \
  -e SCBL_BRIDGE_SECRET -e OPENROUTER_API_KEY \
  scbl-brain
```

- `--restart unless-stopped` starts the brain again after a reboot.
- `-v /path/on/host/matches:/data` with `BRAIN_MATCH_DIR=/data` keeps the match logs in a folder on the host. You can read them in a file manager, and they stay when you replace the container.
- The other choice is a Docker volume: `-v scbl-matches:/data` with the same `BRAIN_MATCH_DIR=/data`. The logs then live inside Docker's storage and are harder to reach.
- `-e SCBL_BRIDGE_SECRET` with no value copies the variable from your shell. Export it first.
- Under plain `sudo`, that copies nothing, because `sudo` clears the environment. The container then exits at once. Either add your user to the `docker` group (`sudo usermod -aG docker $USER`, then log in again) and run `docker` without `sudo`, or use `sudo -E docker run ...`. Do not put the secret on the command line.
- The image sets `BRAIN_HOST=0.0.0.0` inside the container, so the brain accepts connections from other containers.
- Publish the port on your LAN address only. Never write a bare `-p 8765:8765`.
- Make sure the machine's firewall allows port 8765 only from your LAN.

### Check that the brain works

```
curl -H "Authorization: Bearer $SCBL_BRIDGE_SECRET" http://HOST:PORT/health
```

Replace `HOST:PORT` with the brain's address, for example `192.0.2.10:8765`.
To find the machine's home-network address, run `hostname -I`. That command does not exist on every system.
Then use `ip route get 1.1.1.1` and read the address after `src`.
Give the brain machine a fixed address (a reservation in your router, or a static address). If the address changes, `brainUrl` breaks after a reboot.
A healthy brain answers `{"ok": true, "models": {...}}`.
Without the header it answers 401.

NOTE: Run this only in a shell you trust, and do not paste a real secret into a command. The example reads the secret from the `SCBL_BRIDGE_SECRET` environment variable so it stays out of your shell history.

## 4. The mod

1. Copy the four jars into the server's `mods` folder.
1. Start the server once. The mod writes `config/scbl-bridge.json` with defaults if it is missing.
1. Stop the server. Edit `config/scbl-bridge.json`.
1. Start the server again.

A complete example:

```json
{
  "brainUrl": "http://192.0.2.10:8765",
  "arena": {
    "dimension": "minecraft:overworld",
    "x": 0,
    "y": -60,
    "z": 0
  },
  "deadlineMs": 180000,
  "playerModels": ["deepseek-flash-low"],
  "challengeCooldownSeconds": 300
}
```

| Key | Default | Meaning |
|---|---|---|
| `brainUrl` | `http://127.0.0.1:8765` | Where the brain listens. |
| `arena.dimension` | `minecraft:overworld` | Dimension for matches that an op starts from the console. |
| `arena.x`, `arena.y`, `arena.z` | `0`, `-60`, `0` | Block where those matches happen. Matches started by a player happen at that player. |
| `deadlineMs` | `180000` | How long a model has to answer a move, in milliseconds. The mod waits this long plus 15 seconds for the brain. |
| `playerModels` | `["deepseek-flash-low"]` | Models that players without op may challenge. Ops may use any model. |
| `challengeCooldownSeconds` | `300` | Seconds a player without op must wait between challenges. Ops are exempt. |

The default arena `y` of `-60` suits a flat world. A void world has no ground there. See section 6 and the troubleshooting table.

Leave out `playerModels` and `challengeCooldownSeconds` to use the defaults.
Every id in `playerModels` must be a key in `brain/models.json`.
If the file cannot be read, the mod logs a warning and uses all defaults.

## Updating

Use this when you have a new version of the mod or the brain.
No match should be running while you replace anything. Run `/scbl status` first.

The mod:

1. Build the new jar: `cd mod && ./gradlew build --no-daemon`. The jar is in `mod/build/libs/`.
1. In Crafty, delete the old scbl jar from `mods/`. Two scbl jars clash.
1. Upload the new jar to `mods/`.
1. Restart the server.

The brain (Docker):

1. In the repo clone, run `git pull --ff-only`.
1. Build the image from the repo root: `docker build -f brain/Dockerfile -t scbl-brain .`
1. Put the secret and the key in your shell:

```
read -rs SCBL_BRIDGE_SECRET; export SCBL_BRIDGE_SECRET
read -rs OPENROUTER_API_KEY; export OPENROUTER_API_KEY
```

1. Remove the old container: `docker rm -f scbl-brain`
1. Run the same `docker run` command as in section 3 (Option B). Use your LAN address in place of `192.0.2.10`.
1. Check it with the health curl from section 3.

The secret must be the same value as the one in Crafty's Server Execution Command (`env SCBL_BRIDGE_SECRET=YOUR_SECRET`).

## 5. The teams

Team files go in `config/scbl/teams/NAME.txt` in the server folder.
`NAME` uses letters, digits, `_` and `-`.

- One Pokémon per line, in Cobblemon properties: `species level=50 ability=... moves=a,b,c,d`.
- Blank lines and lines that start with `#` are skipped.
- A team needs at least one Pokémon.

Two sample teams:

`config/scbl/teams/a.txt`
```
charizard level=50
blastoise level=50
venusaur level=50
```

`config/scbl/teams/b.txt`
```
pikachu level=50
gengar level=50
snorlax level=50
```

### Skins (optional)

Each model's NPC can wear its own skin, so viewers can tell the bots apart. Without a skin file the NPC keeps its default look. Every NPC uses Cobblemon's `cobblemon:standard` class (the only one with player-model skins), so a skin file shows every time. The server log has one line per seat at spawn: `[scbl] MATCH seat=0 npc class=cobblemon:standard`.

- Put a PNG at `config/scbl/skins/KEY.png` in the server folder, where `KEY` is a key in `brain/models.json` (for example `claude-sonnet.png`).
- `KEY` may only have letters, digits, `_` and `-`. Any other key is refused, so a model key can never point outside the folder.
- The PNG must be a Minecraft skin: 64 by 64, or 64 by 32 for the old format. The file must be 64 KB or smaller.
- Arms are classic (wide) by default. For slim (Alex-style) arms, add an empty file `KEY.slim` next to the PNG.
- The skin travels in the NPC's entity data, so players need no resource pack. The mod makes no network calls and looks up no player names.
- The file is read once when a match starts. Change a skin and the next match uses it.
- If the file is missing or not valid, the match goes on with the default look and the log has one line: `[scbl] skin for KEY not used: REASON`.
- You can export a skin PNG from any Minecraft skin editor, or download one from a public skin gallery and check its licence.
- Both seats of a match may use the same model; they then wear the same skin.

## 6. The commands

| Command | Who | Example |
|---|---|---|
| `/scbl match <modelA> <teamA> <modelB> <teamB>` | Op | `/scbl match random a random b` |
| `/scbl challenge <model> <team>` | Any player | `/scbl challenge deepseek-flash-low a` |
| `/scbl stop [matchId]` | Op | `/scbl stop` or `/scbl stop 2026-01-01T12-00-00_random-vs-random` |
| `/scbl status` | Op | `/scbl status` |
| `/scbl watch [matchId]` | Any player | `/scbl watch` or `/scbl watch 2026-01-01T12-00-00_random-vs-random` |

- `match` pits two models against each other. From the console it uses the `arena` block. From a player it uses the player's position.
- When a player starts a match, model A's NPC appears 3 blocks in front of the player and model B's 3 blocks behind. They face each other, with the player between them. A console match puts them 6 blocks apart on the x axis, also facing each other.
- **Not yet seen in a game:** the facing was not seen working every time. See Known issues.
- A console match always uses the `arena` block. In a void world there is no ground there, and the NPCs fall (`died: ... fell out of the world`). There are two fixes:
  - Run `/scbl match` as an op player standing on a block. A player match starts at the player.
  - Or build a floor, for example `/fill -15 64 -15 15 64 15 minecraft:stone`, and set `arena.y` one block above it (here `65`).
- `challenge` makes an NPC trainer appear 4 blocks in front of you. You need a healthy party. You cannot start a second challenge during one.
- Players without op may use only the models in `playerModels`, and wait out the cooldown.
- `stop` with no id ends every running match. With an id it ends that match.
- `status` lists matches.
- `watch` adds you as a spectator of a running model-vs-model match, through Cobblemon's own spectator route. With no id it picks the match if only one is running, and lists the ids if there are several. You cannot watch while in a battle of your own. You can only look: the command gives you no way to change the battle. **Not yet seen in a game:** no Minecraft client exists overnight, so the spectator view was never watched live, and the spectator add was not run against a live match in the smoke test (only the choice logic is unit-tested). Try it live once, including that the view closes when the match ends (that part is inferred from Cobblemon, not tested).

Model ids are the keys in `brain/models.json`, for example `random`, `deepseek-flash-low`, `claude-sonnet`.
`random` needs no API key.

## 7. First test

Other mods in the `mods` folder, for example EasyNPC or WorldEdit, are not needed.
If the server misbehaves, remove them and test again.

- [ ] The `curl` health check answers `{"ok": true, ...}`.
- [ ] The server log has the line `[scbl] bridge loaded`.
- [ ] Both sample teams exist in `config/scbl/teams/`.
- [ ] Run `/scbl match random a random b` as op. A winner appears. A match takes a few minutes.
- [ ] To see a match, stand near the arena. The NPCs send their Pokémon out in the world, so you see them only when a player is close.
- [ ] Join as a player. Run `/scbl challenge deepseek-flash-low a`. Known to freeze, see Known issues. The NPC appears and battles you. (This uses a paid model, so `OPENROUTER_API_KEY` must be set on the brain. To try it free, run it as op with `random`.)

These three cannot run headless. They need a person in the game:

- [ ] Run `/scbl watch` while a match runs. You see the match as a spectator.
- [ ] Put a skin file for one model in `config/scbl/skins/`. It shows on that model's NPC.
- [ ] Run `/scbl match` as a player. Both NPCs face each other at the start.

## 8. If something goes wrong

| Symptom | Fix |
|---|---|
| The server stops at start-up and you run Java 22 or newer | The error says `Replace 'Java HotSpot(TM) 64-Bit Server VM' (java) 22 with version 21`. Start the server with a Java 21 install. Check `java -version`. |
| `brain unreachable` in chat, or `fallback p1 ConnectException` in the server log. Moves become random. | The brain is down or `brainUrl` is wrong. Run the health check from the Minecraft machine. Check the host, the port and the firewall. In Docker, `BRAIN_HOST` must be `0.0.0.0` (the image sets it) and the port must be published. |
| `brain unreachable` and a 401 from the health check | The two `SCBL_BRIDGE_SECRET` values differ. Set the same value on both and restart both. |
| `brain unreachable` and the message `SCBL_BRIDGE_SECRET is not set` | The Minecraft server has no `SCBL_BRIDGE_SECRET`. Set it and restart the server. |
| `brain unreachable: IllegalStateException SCBL_BRIDGE_SECRET is not set`, but the Crafty container has the variable | Crafty does not pass its environment to the server. Put `env SCBL_BRIDGE_SECRET=YOUR_SECRET` in front of the Server Execution Command (section 2). |
| The NPCs fall out of the world (`died: ... fell out of the world`) | A void world has no ground at the arena. Run `/scbl match` as an op standing on a block, or build a floor and set `arena.y` one block above it (section 6). |
| The brain container exits at once, and `docker logs scbl-brain` says the secret is not set | You ran `docker` under plain `sudo`, which clears the environment, so the secret was empty. Add your user to the `docker` group, or use `sudo -E` (section 3). |
| `fallback p1 HttpTimeoutException` (or `TimeoutException`) in the server log | The brain did not answer in time. Use a faster model or raise `deadlineMs`. |
| Brain log lines with `"fallback": true` and `"reasoning": "fallback: deadline"` | The model was slower than the deadline. The brain played a random legal move. |
| Brain log lines with `"reasoning": "fallback: HTTP <status>"` (for example `fallback: HTTP 429`), or an `http_errors` list such as `[429]` | The provider answered with that HTTP status. The brain retries once after about 1 s on 429 and 500 to 599 if the deadline allows; `http_errors` lists every failed status in the decision, also when the retry worked. Open Activity on OpenRouter and look for failed requests at that time, then check the credit balance and the key's limits (rate and spend). 401 means the key is wrong; 402 means no credit. |
| Brain log lines with `"reasoning": "fallback: RuntimeError"` and no model reply | The model's key variable (for example `OPENROUTER_API_KEY`) is not set on the brain. Set the key and restart the brain. |
| `unknown model 'X'; the brain has: ...` | Use one of the listed ids. A player sees only "that model is not available to players". Add the id to `playerModels` to allow it. |
| `team file missing: config/scbl/teams/X.txt` | Create the team file. A player sees only "that team was not found". |
| `you must wait N s before your next challenge` | The cooldown. Wait, or lower `challengeCooldownSeconds`. |
| The NPC has the default skin | The file name must equal the model key that fights: `KEY.png`, for example `claude-sonnet.png`. It is looked up in `config/scbl/skins/` of the server folder. It must be a valid 64 by 64 (or 64 by 32) PNG of 64 KB or less. The server log has the line `[scbl] skin for KEY not used: REASON`; search the log for `skin`. Also check the `npc class=` line for that seat: it must say `cobblemon:standard`; if the class was missing the log says `NPC class cobblemon:standard not found, using random` and the skin may not show. A challenge against a different model than the one with the file shows the default skin. |
| A match ends with reason `stalled` | The battle made no progress. The server log shows `no new request for N s, ending` or `rejected 3 stall fallbacks in a row, ending the match`. Check the server log lines before it, then start the match again. |

## Known issues

- `/scbl challenge` freezes after the first turn on a live server (MOD-52). The cause was not found. Guards and `[scbl]` log lines were added. The match ends as `stalled` after 10 minutes.
- NPC facing can drift (MOD-55). NPCs may not keep facing each other. Not yet seen working in a game.

## 9. Where the logs are

- The Minecraft server log is in the server's `logs/latest.log`. Search it for `[scbl]`.
- The brain writes one line per move to `BRAIN_MATCH_DIR/<match id>.jsonl`. The match id looks like `2026-01-01T12-00-00_random-vs-random`.
- The last line of a finished match is the result. It has `"result": true`, plus `winner`, `winner_name`, `seats`, `reason`, `turns` and `duration_s`:

```
{"time": "...", "result": true, "match_id": "...", "winner": "p2", "winner_name": "random", "seats": {"p1": "random", "p2": "random"}, "reason": "victory", "turns": 26, "duration_s": 163}
```

- Read it with: `grep '"result"' BRAIN_MATCH_DIR/*.jsonl`
- `reason` is `victory` for a normal finish. Other values show why a match ended early, such as `stalled`, `timeout` or `aborted`.
- A move line with `"fallback": true` means a random legal move was played instead of the model's answer.
- A line with `"mod_fallback": true` means the mod replaced a decision. Read its `reason` field.
