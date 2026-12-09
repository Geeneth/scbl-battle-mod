"""Invariant 4's stated bound must match the code (MOD-38): model deadline + margin, in seconds."""
import pathlib
import re

import brain

ROOT = pathlib.Path(__file__).resolve().parent.parent


def test_invariant_4_matches_code():
    java = (ROOT / "mod/src/main/java/scbl/bridge/BrainClient.java").read_text()
    deadline_ms = int(re.search(r"DEFAULT_DEADLINE_MS\s*=\s*(\d+)", java).group(1))
    margin_s = int(re.search(r"MARGIN\s*=\s*Duration\.ofSeconds\((\d+)\)", java).group(1))
    assert deadline_ms == brain.DEFAULT_DEADLINE_MS, "mod and brain default deadlines differ"
    line = next(l for l in (ROOT / "docs/invariants.md").read_text().splitlines() if l.startswith("4."))
    m = re.search(r"within the model deadline plus (\d+) s", line)
    assert m, f"invariant 4 has no 'within the model deadline plus M s': {line}"
    assert int(m.group(1)) == margin_s, f"invariant 4 says {m.group(1)} s, code MARGIN is {margin_s} s"
    assert not re.search(r"\b(90|105|180|195) ?s\b", line), f"invariant 4 must not hard-code the deadline: {line}"


def test_smoke_config_uses_default_deadline():
    sh = (ROOT / "scripts/smoke-match.sh").read_text()
    assert f'"deadlineMs":{brain.DEFAULT_DEADLINE_MS}' in sh


if __name__ == "__main__":
    test_invariant_4_matches_code()
    test_smoke_config_uses_default_deadline()
    print("ok")
