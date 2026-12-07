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
printf '{"brainUrl":"http://127.0.0.1:%s","arena":{"dimension":"minecraft:overworld","x":0,"y":-60,"z":0},"deadlineMs":45000}\n' "$BRAIN_PORT" > config/scbl-bridge.json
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
start_brain() {
  BRAIN_HOST=127.0.0.1 BRAIN_PORT=$BRAIN_PORT BRAIN_MATCH_DIR="$PWD/brain-matches" \
    python3 ../brain/brain.py >brain.log 2>&1 &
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
[ "$(log_lines '\[scbl\] fallback')" = 0 ] || fail "mod fallbacks in a healthy match"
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

# ---- 2. failure drill: kill the brain after turn 2, the match must still end ----
FALLBACKS_BEFORE=$(log_lines '\[scbl\] fallback')
send "scbl match random a random b"
sleep 3
ID2=$(ls -t brain-matches | grep -v "^$ID1" | head -1 | sed 's/\.jsonl$//')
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
  [ -z "$ID2" ] && ID2=$(ls -t brain-matches | grep -v "^$ID1" | head -1 | sed 's/\.jsonl$//')
done
stop_brain
wait_log "$ID2 winner=" 600
[ "$(log_lines '\[scbl\] fallback')" -gt "$FALLBACKS_BEFORE" ] || fail "brain was killed but no [scbl] fallback lines"
[ "$(log_lines '|error|')" = 0 ] || fail "|error| lines in the server log"
wait_log "$ID2 cleaned up" 60
echo "smoke: failure drill ok ($ID2)"

send stop
for _ in $(seq 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
echo "SMOKE PASS: booted in ~${waited}s, random vs random ended with a winner, brain-killed match ended too"
