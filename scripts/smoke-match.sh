#!/usr/bin/env bash
# Build the mod, boot the headless test server with it, and check it loads cleanly.
# Exit 0 = pass. The server log is kept at .server/smoke.log.
# Needs Java 21 exactly (Cobblemon refuses 22): set JAVA_HOME if java on PATH is another version.
# MOD-14 extends this: start the brain and run "scbl match random a random b" until a winner.
set -euo pipefail
cd "$(dirname "$0")/.."
BOOT_TIMEOUT=${BOOT_TIMEOUT:-600}

scripts/fetch-server.sh
(cd mod && ./gradlew build --no-daemon -q)
rm -f .server/mods/scbl-bridge-*.jar
cp "$(ls mod/build/libs/scbl-bridge-*.jar | grep -v sources | head -1)" .server/mods/

cd .server
LOG=smoke.log
: > "$LOG"
rm -f cmds && mkfifo cmds
exec 3<>cmds   # hold the fifo open so the server never sees EOF
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Xmx3G -jar fabric-server-launch.jar nogui <cmds >"$LOG" 2>&1 &
PID=$!
cleanup() { kill "$PID" 2>/dev/null || true; sleep 2; kill -9 "$PID" 2>/dev/null || true; exec 3>&-; rm -f cmds; }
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

send stop
for _ in $(seq 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
echo "SMOKE PASS: server booted in ~${waited}s with scbl-bridge loaded"
