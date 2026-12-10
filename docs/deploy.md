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
In Crafty, add it to the server's environment in the server settings, or export it in the start script.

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

**Untested.** I did not run any Docker command in this guide. No Docker was available when I wrote it.
Check each command on your machine before you rely on it.

Build from the repo root:

```
docker build -f brain/Dockerfile -t scbl-brain .
```

Run it. Replace `192.0.2.10` with the LAN address of the machine that runs Docker:

```
docker run -d --name scbl-brain --restart unless-stopped \
  -p 192.0.2.10:8765:8765 \
  -v scbl-matches:/data -e BRAIN_MATCH_DIR=/data \
  -e SCBL_BRIDGE_SECRET -e OPENROUTER_API_KEY \
  scbl-brain
```

- `--restart unless-stopped` starts the brain again after a reboot.
- `-v scbl-matches:/data` with `BRAIN_MATCH_DIR=/data` keeps the match logs when you replace the container.
- `-e SCBL_BRIDGE_SECRET` with no value copies the variable from your shell. Export it first.
- The image sets `BRAIN_HOST=0.0.0.0` inside the container, so the brain accepts connections from other containers.
- Publish the port on your LAN address only. Never write a bare `-p 8765:8765`.
- Make sure the machine's firewall allows port 8765 only from your LAN.

### Check that the brain works

```
curl -H "Authorization: Bearer $SCBL_BRIDGE_SECRET" http://HOST:PORT/health
```

Replace `HOST:PORT` with the brain's address, for example `192.0.2.10:8765`.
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

Leave out `playerModels` and `challengeCooldownSeconds` to use the defaults.
Every id in `playerModels` must be a key in `brain/models.json`.
If the file cannot be read, the mod logs a warning and uses all defaults.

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

## 6. The commands

| Command | Who | Example |
|---|---|---|
| `/scbl match <modelA> <teamA> <modelB> <teamB>` | Op | `/scbl match random a random b` |
| `/scbl challenge <model> <team>` | Any player | `/scbl challenge deepseek-flash-low a` |
| `/scbl stop [matchId]` | Op | `/scbl stop` or `/scbl stop 2026-01-01T12-00-00_random-vs-random` |
| `/scbl status` | Op | `/scbl status` |

- `match` pits two models against each other. From the console it uses the `arena` block. From a player it uses the player's position.
- `challenge` makes an NPC trainer appear 4 blocks in front of you. You need a healthy party. You cannot start a second challenge during one.
- Players without op may use only the models in `playerModels`, and wait out the cooldown.
- `stop` with no id ends every running match. With an id it ends that match.
- `status` lists matches.

Model ids are the keys in `brain/models.json`, for example `random`, `deepseek-flash-low`, `claude-sonnet`.
`random` needs no API key.

## 7. First test

- [ ] The `curl` health check answers `{"ok": true, ...}`.
- [ ] The server log has the line `[scbl] bridge loaded`.
- [ ] Both sample teams exist in `config/scbl/teams/`.
- [ ] Run `/scbl match random a random b` as op. A winner appears. A match takes a few minutes.
- [ ] Join as a player. Run `/scbl challenge deepseek-flash-low a`. The NPC appears and battles you. (This uses a paid model, so `OPENROUTER_API_KEY` must be set on the brain. To try it free, run it as op with `random`.)

## 8. If something goes wrong

| Symptom | Fix |
|---|---|
| The server stops at start-up and you run Java 22 or newer | The error says `Replace 'Java HotSpot(TM) 64-Bit Server VM' (java) 22 with version 21`. Start the server with a Java 21 install. Check `java -version`. |
| `brain unreachable` in chat, or `fallback p1 ConnectException` in the server log. Moves become random. | The brain is down or `brainUrl` is wrong. Run the health check from the Minecraft machine. Check the host, the port and the firewall. In Docker, `BRAIN_HOST` must be `0.0.0.0` (the image sets it) and the port must be published. |
| `brain unreachable` and a 401 from the health check | The two `SCBL_BRIDGE_SECRET` values differ. Set the same value on both and restart both. |
| `brain unreachable` and the message `SCBL_BRIDGE_SECRET is not set` | The Minecraft server has no `SCBL_BRIDGE_SECRET`. Set it and restart the server. |
| `fallback p1 HttpTimeoutException` (or `TimeoutException`) in the server log | The brain did not answer in time. Use a faster model or raise `deadlineMs`. |
| Brain log lines with `"fallback": true` and `"reasoning": "fallback: deadline"` | The model was slower than the deadline. The brain played a random legal move. |
| Brain log lines with `"reasoning": "fallback: RuntimeError"` and no model reply | Most likely the model's key variable (for example `OPENROUTER_API_KEY`) is not set on the brain, or the provider answered with an error. Set the key and restart the brain. |
| `unknown model 'X'; the brain has: ...` | Use one of the listed ids. A player sees only "that model is not available to players". Add the id to `playerModels` to allow it. |
| `team file missing: config/scbl/teams/X.txt` | Create the team file. A player sees only "that team was not found". |
| `you must wait N s before your next challenge` | The cooldown. Wait, or lower `challengeCooldownSeconds`. |
| A match ends with reason `stalled` | The battle made no progress. The server log shows `no new request for N s, ending` or `rejected 3 stall fallbacks in a row, ending the match`. Check the server log lines before it, then start the match again. |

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
