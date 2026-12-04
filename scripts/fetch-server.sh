#!/usr/bin/env bash
# Download a headless Fabric 1.21.1 test server with Cobblemon into .server/ (gitignored).
# Safe to re-run: files already present with the right sha1 are kept.
set -euo pipefail
cd "$(dirname "$0")/.."
S=.server
mkdir -p "$S/mods"

sha1() { if command -v sha1sum >/dev/null; then sha1sum "$1" | cut -d' ' -f1; else shasum "$1" | cut -d' ' -f1; fi; }
get() { # url dest [sha1]
  if [ -f "$2" ] && { [ -z "${3:-}" ] || [ "$(sha1 "$2")" = "$3" ]; }; then return; fi
  echo "fetch $2"
  curl -fsSL "$1" -o "$2.part" && mv "$2.part" "$2"
  if [ -n "${3:-}" ] && [ "$(sha1 "$2")" != "$3" ]; then echo "sha1 mismatch: $2" >&2; rm -f "$2"; exit 1; fi
}

get https://meta.fabricmc.net/v2/versions/loader/1.21.1/0.20.1/1.1.2/server/jar "$S/fabric-server-launch.jar"
get https://cdn.modrinth.com/data/MdwFAVRL/versions/PdOzYHKU/Cobblemon-fabric-1.8.4%2B1.21.1.jar \
    "$S/mods/Cobblemon-fabric-1.8.4+1.21.1.jar" 587973321ae6d0762b38a2e19632f5cfdce7c2df
get https://cdn.modrinth.com/data/P7dR8mSH/versions/5SwzqWUu/fabric-api-0.116.18%2B1.21.1.jar \
    "$S/mods/fabric-api-0.116.18+1.21.1.jar" 584d303f646287ee6be059ecb2fc451255be9ee9
get https://cdn.modrinth.com/data/Ha28R6CL/versions/SKW1BTL3/fabric-language-kotlin-1.14.2%2Bkotlin.2.4.21.jar \
    "$S/mods/fabric-language-kotlin-1.14.2+kotlin.2.4.21.jar" f1d4ab6ecd54d9782521333a87eb50724ecb03e0

echo eula=true > "$S/eula.txt"
# Port 25570 so it never clashes with a real server on 25565. Flat, small world for speed.
[ -f "$S/server.properties" ] || cat > "$S/server.properties" <<'P'
server-port=25570
server-ip=127.0.0.1
online-mode=false
level-type=minecraft\:flat
view-distance=4
simulation-distance=4
spawn-protection=0
difficulty=easy
motd=SCBL test server
P
echo "test server ready in $S"
