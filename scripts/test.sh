#!/usr/bin/env bash
# All fast tests: mod build + JUnit, then every brain test file. CI runs exactly this.
set -euo pipefail
cd "$(dirname "$0")/.."
(cd mod && ./gradlew build test --no-daemon -q)
shopt -s nullglob
for t in brain/test_*.py tests/locked/brain/test_*.py; do
  echo "python3 $t"
  python3 "$t"
done
echo "tests ok"
