#!/usr/bin/env bash
# Build the mod, boot the headless test server with it, and check it loads cleanly.
# Exit 0 = pass. The server log is kept at .server/smoke.log.
# Needs Java 21 exactly (Cobblemon refuses 22): set JAVA_HOME if java on PATH is another version.
# Then it starts the brain on 127.0.0.1 and plays random vs random to a winner, and repeats it killing the brain
# after turn 2 (the failure drill). Both must end with a winner and the NPCs/chunk cleaned up.
set -euo pipefail
cd "$(dirname "$0")/.."
BOOT_TIMEOUT=${BOOT_TIMEOUT:-600}

scripts/fetch-server.sh
(cd mod && ./gradlew build --no-daemon -q)
rm -f .server/mods/scbl-bridge-*.jar
cp "$(ls mod/build/libs/scbl-bridge-*.jar | grep -v sources | head -1)" .server/mods/

cd .server
mkdir -p config/scbl/teams
printf 'charizard level=50\nblastoise level=50\nvenusaur level=50\n' > config/scbl/teams/a.txt
printf 'pikachu level=50\ngengar level=50\nsnorlax level=50\n' > config/scbl/teams/b.txt
BRAIN_PORT=${BRAIN_PORT:-18765}
printf '{"brainUrl":"http://127.0.0.1:%s","arena":{"dimension":"minecraft:overworld","x":0,"y":-60,"z":0},"deadlineMs":180000,"brainTimeoutMs":30000}\n' "$BRAIN_PORT" > config/scbl-bridge.json
# A throwaway secret for this run only; never written to a file or the log.
export SCBL_BRIDGE_SECRET=${SCBL_BRIDGE_SECRET:-smoke-$(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')}
rm -rf brain-matches; mkdir brain-matches
LOG=smoke.log
: > "$LOG"
rm -f cmds && mkfifo cmds
exec 3<>cmds   # hold the fifo open so the server never sees EOF
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Xmx3G -jar fabric-server-launch.jar nogui <cmds >"$LOG" 2>&1 &
PID=$!
BRAIN_PID=
start_brain() { # [script]; slow-brain.py answers p1's turn SLOW_TURN (2) after SLOW_S seconds
  BRAIN_HOST=127.0.0.1 BRAIN_PORT=$BRAIN_PORT BRAIN_MATCH_DIR="$PWD/brain-matches" BRAIN_SLOW_S=${SLOW_S:-6} BRAIN_SLOW_TURN=${SLOW_TURN:-2} \
    python3 "../${1:-brain/brain.py}" >brain.log 2>&1 &
  BRAIN_PID=$!
  for _ in $(seq 30); do
    curl -fs -H "Authorization: Bearer $SCBL_BRIDGE_SECRET" "http://127.0.0.1:$BRAIN_PORT/health" >/dev/null 2>&1 && return
    sleep 1
  done
  fail "brain did not start (see .server/brain.log)"
}
stop_brain() { [ -n "$BRAIN_PID" ] && kill "$BRAIN_PID" 2>/dev/null || true; BRAIN_PID=; }
cleanup() { stop_brain; kill "$PID" 2>/dev/null || true; sleep 2; kill -9 "$PID" 2>/dev/null || true; exec 3>&-; rm -f cmds; }
trap cleanup EXIT
send() { echo "$1" >&3; }
fail() { echo "SMOKE FAIL: $1" >&2; tail -40 "$LOG" >&2; exit 1; }

waited=0
until grep -q 'Done (' "$LOG"; do
  kill -0 "$PID" 2>/dev/null || fail "server exited during boot"
  [ "$waited" -ge "$BOOT_TIMEOUT" ] && fail "no 'Done (' after ${BOOT_TIMEOUT}s"
  sleep 2; waited=$((waited + 2))
done
grep -q '\[scbl\] bridge loaded' "$LOG" || fail "mod did not load"

# Waits until $2 appears in the server log after line $1 (counted from the log start); echoes the match line.
wait_log() { # pattern timeout_s
  local n=0
  until grep -q -- "$1" "$LOG"; do
    kill -0 "$PID" 2>/dev/null || fail "server exited waiting for '$1'"
    [ "$n" -ge "$2" ] && fail "timed out after ${2}s waiting for '$1'"
    sleep 1; n=$((n + 1))
  done
}
log_lines() { grep -c -- "$1" "$LOG" || true; }

start_brain

# ---- 1. random vs random: a winner, no error lines, no fallbacks ----
send "scbl match random a random b"
wait_log 'winner=' 600
ID1=$(grep -o '\[scbl\] [^ ]* winner=' "$LOG" | head -1 | cut -d' ' -f2)
[ "$(log_lines '|error|')" = 0 ] || fail "|error| lines in the server log"
[ "$(log_lines '\[scbl\] fallback p[0-9]')" = 0 ] || fail "mod fallbacks in a healthy match"
wait_log "\[scbl\] $ID1 cleaned up" 60
grep -q -- "$ID1 cleaned up" "$LOG" || fail "NPCs not despawned"
send "forceload query"
wait_log 'No force loaded chunks\|force loaded chunks' 30
grep -q 'No force loaded chunks' "$LOG" || fail "arena chunk still force-loaded after cleanup"
python3 -I - "brain-matches/$ID1.jsonl" <<'PY' || fail "brain log check failed for the first match"
import json, sys
rows = [json.loads(l) for l in open(sys.argv[1])]
dec = [r for r in rows if not r.get("result")]
assert dec, "no decision lines"
assert all(r["options"] for r in dec), "a decision had no options"
assert not any(r["fallback"] for r in dec), "brain fell back"
assert rows[-1].get("result"), "no final result line"
PY
echo "smoke: match 1 ok ($ID1)"

# ---- 2. timeout drill: the brain is UP but answers one turn after the mod's timeout ----
# Every "[scbl] fallback pN reason" server-log line must be one mod_fallback line in the match jsonl (same seat and
# turn), and the decision the brain logged late must read as a fallback. Fallbacks while the brain is DOWN (drill 3)
# can't be reported: nothing is there to receive them, so they only show in the server log.
stop_brain; SLOW_S=33 start_brain scripts/slow-brain.py   # 33 s > the mod's 30 s wait for the brain
TIMEOUTS_BEFORE=$(log_lines '\[scbl\] fallback p[0-9]')
send "scbl match random a random b"
wait_log "winner=" 600  # match 1's winner line is already there; wait for the second one below
n=0; until [ "$(grep -c 'winner=' "$LOG")" -ge 2 ]; do
  kill -0 "$PID" 2>/dev/null || fail "server exited in the timeout drill"
  sleep 1; n=$((n + 1)); [ "$n" -ge 600 ] && fail "timeout drill match never ended"
done
IDT=$(grep -o '\[scbl\] [^ ]* winner=' "$LOG" | sed -n 2p | cut -d' ' -f2)
sleep 8  # the late decision is logged ~6 s after the mod gave up
TIMEOUTS=$(( $(log_lines '\[scbl\] fallback p[0-9]') - TIMEOUTS_BEFORE ))
[ "$TIMEOUTS" -ge 1 ] || fail "timeout drill: the mod never timed out"
grep -q 'fallback p[0-9] .*Timeout' "$LOG" || fail "timeout drill: not a timeout"
python3 -I - "brain-matches/$IDT.jsonl" "$TIMEOUTS" <<'PY' || fail "timeout drill: brain log does not match the server log"
import json, sys
rows = [json.loads(l) for l in open(sys.argv[1])]
rep = [r for r in rows if r.get("mod_fallback")]
assert len(rep) == int(sys.argv[2]), f"{len(rep)} mod_fallback lines vs {sys.argv[2]} server-log fallbacks"
assert any(r["seat"] == "p1" and r["turn"] in (2, 3) and "Timeout" in r["reason"] for r in rep), "no p1 turn 2 timeout"
for r in rep:
    d = [x for x in rows if not x.get("mod_fallback") and not x.get("result") and x.get("options")
         and x["seat"] == r["seat"] and x["turn"] == r["turn"]]
    assert d and all(x["fallback"] and x.get("replaced_by_mod") for x in d), f"replaced decision not marked: {r}"
PY
wait_log "$IDT cleaned up" 60
echo "smoke: timeout drill ok ($IDT, $TIMEOUTS fallbacks)"
stop_brain

# ---- 2b. slow-answer drill (MOD-41): p1 takes 20 s on turn 4 while p2 answers at once. Cobblemon's turn() wipes the
# fast seat's answer about 7 s in; the mod must apply it again, so the match ends with a winner and no stall fallback ----
SLOW_S=20 SLOW_TURN=4 start_brain scripts/slow-brain.py
FALLBACKS_BEFORE=$(log_lines '\[scbl\] fallback p[0-9]')
STALLS_BEFORE=$(log_lines 'stall state')
send "scbl match random a random b"
n=0; until [ "$(grep -c 'winner=' "$LOG")" -ge 3 ]; do
  kill -0 "$PID" 2>/dev/null || fail "server exited in the slow-answer drill"
  sleep 1; n=$((n + 1)); [ "$n" -ge 600 ] && fail "slow-answer drill match never ended"
done
IDS=$(grep -o '\[scbl\] [^ ]* winner=' "$LOG" | sed -n 3p | cut -d' ' -f2)
grep -q "$IDS winner=p[12] " "$LOG" || fail "slow-answer drill: no winner"
[ "$(log_lines 'stall state')" = "$STALLS_BEFORE" ] || fail "slow-answer drill: a stall fallback fired"
[ "$(log_lines '\[scbl\] fallback p[0-9]')" = "$FALLBACKS_BEFORE" ] || fail "slow-answer drill: a fallback fired"
grep -q "$IDS p[12] answer was cleared by Cobblemon" "$LOG" || fail "slow-answer drill: the cleared answer was never seen (drill did not hit the bug)"
wait_log "$IDS cleaned up" 60
echo "smoke: slow-answer drill ok ($IDS)"
stop_brain; start_brain

# ---- 3. failure drill: kill the brain after turn 2, the match must still end ----
FALLBACKS_BEFORE=$(log_lines '\[scbl\] fallback p[0-9]')
send "scbl match random a random b"
sleep 3
ID2=$(ls -t brain-matches | grep -v "^$ID1" | grep -v "^$IDT" | grep -v "^$IDS" | head -1 | sed 's/\.jsonl$//')
n=0
until [ -n "$ID2" ] && python3 -I - "brain-matches/$ID2.jsonl" <<'PY'
import json, sys
try:
    rows = [json.loads(l) for l in open(sys.argv[1])]
except FileNotFoundError:
    sys.exit(1)
sys.exit(0 if any((r.get("turn") or 0) >= 2 for r in rows) else 1)
PY
do
  sleep 0.3; n=$((n + 1)); [ "$n" -ge 2000 ] && fail "match 2 never reached turn 2"
  [ -z "$ID2" ] && ID2=$(ls -t brain-matches | grep -v "^$ID1" | grep -v "^$IDT" | grep -v "^$IDS" | head -1 | sed 's/\.jsonl$//')
done
stop_brain
wait_log "$ID2 winner=" 600
[ "$(log_lines '\[scbl\] fallback p[0-9]')" -gt "$FALLBACKS_BEFORE" ] || fail "brain was killed but no [scbl] fallback lines"
[ "$(log_lines '|error|')" = 0 ] || fail "|error| lines in the server log"
wait_log "$ID2 cleaned up" 60
echo "smoke: failure drill ok ($ID2)"

# ---- 4. MOD-47: the stub model builds the full prompt offline; the type facts must reach it (own and revealed) ----
start_brain
send "scbl match stub a stub b"
n=0; until [ "$(grep -c 'winner=' "$LOG")" -ge 5 ]; do
  kill -0 "$PID" 2>/dev/null || fail "server exited in the stub match"
  sleep 1; n=$((n + 1)); [ "$n" -ge 600 ] && fail "stub match never ended"
done
IDF=$(grep -o '\[scbl\] [^ ]* winner=' "$LOG" | sed -n 5p | cut -d' ' -f2)
python3 -I - "brain-matches/$IDF.jsonl" <<'PY' || fail "stub match: facts did not reach the prompt"
import json, re, sys
rows = [json.loads(l) for l in open(sys.argv[1])]
# The two seats log in no fixed order: judge each seat by its own prompts, picked by the row's seat field.
TYPES = r"(Fire|Water|Normal|Grass|Flying|Dragon|Ground|Psychic|Dark|Steel|Fighting|Rock|Ghost|Ice|Poison|Bug|Electric|Fairy)"
EXPECT = {  # seat: (own species types, revealed opponent types)
    "p1": (["Charizard (Fire/Flying)", "Blastoise (Water)"], r"(Pikachu \(Electric\)|Gengar \(Ghost/Poison\)|Snorlax \(Normal\))"),
    "p2": (["Pikachu (Electric)", "Gengar (Ghost/Poison)"], r"(Charizard \(Fire/Flying\)|Blastoise \(Water\)|Venusaur \(Grass/Poison\))"),
}
for seat, (own, opp) in EXPECT.items():
    users = [r["messages"][-1]["content"] for r in rows if r.get("messages") and r.get("seat") == seat]
    assert users, f"{seat}: no prompts logged"
    first = users[0]
    for sp in own:
        assert sp in first, f"{seat}: own species types missing ({sp})"
    assert re.search(r"moves: .*\(" + TYPES + r", (physical|special|status)", first), f"{seat}: own move facts missing"
    assert re.search(r"- move \d: .*\([A-Z][a-z]+, (physical|special|status)", first), f"{seat}: legal option facts missing"
    joined = "\n".join(users)
    assert re.search(opp, joined), f"{seat}: opponent types missing"
    assert re.search(r"moves seen: [^\n]*\([A-Z][a-z]+, (physical|special|status)", joined), f"{seat}: revealed opponent move facts missing"
PY
wait_log "$IDF cleaned up" 60
echo "smoke: stub prompt facts ok ($IDF)"

# ---- 5. MOD-17: a skin file in place; the match still finishes with a winner and no error lines ----
mkdir -p config/scbl/skins
python3 -I - config/scbl/skins/random.png <<'PY'
import struct, sys, zlib
def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
raw = b"".join(b"\x00" + b"\x40\x80\xc0\xff" * 64 for _ in range(64))  # 64x64 RGBA, one filter byte per row
open(sys.argv[1], "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 6, 0, 0, 0))
                              + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
PY
SKIN_REFUSED_BEFORE=$(log_lines 'skin for random not used')
send "scbl match random a random b"
n=0; until [ "$(grep -c 'winner=' "$LOG")" -ge 6 ]; do
  kill -0 "$PID" 2>/dev/null || fail "server exited in the skin match"
  sleep 1; n=$((n + 1)); [ "$n" -ge 600 ] && fail "skin match never ended"
done
IDK=$(grep -o '\[scbl\] [^ ]* winner=' "$LOG" | sed -n 6p | cut -d' ' -f2)
[ "$(log_lines '|error|')" = 0 ] || fail "skin match: |error| lines in the server log"
[ "$(log_lines 'skin for random not used')" = "$SKIN_REFUSED_BEFORE" ] || fail "skin match: a valid skin was refused"
wait_log "$IDK cleaned up" 60
rm -f config/scbl/skins/random.png
echo "smoke: skin match ok ($IDK)"

stop_brain

send stop
for _ in $(seq 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
echo "SMOKE PASS: booted in ~${waited}s, random vs random ended with a winner, brain-killed match ended too, stub prompt carries type facts, a match with a skin file ended too"
