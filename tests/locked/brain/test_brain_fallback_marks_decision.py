"""Locked: a fallback the mod reports marks the decision it replaced, whichever of the two arrives first (MOD-31).

Run from the repo root: python3 tests/locked/brain/test_brain_fallback_marks_decision.py
"""
import json
import os
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "brain"))
os.environ["SCBL_BRIDGE_SECRET"] = "locked-test"
MATCH_DIR = Path(tempfile.mkdtemp(prefix="brain-fallback-mark-"))
os.environ["BRAIN_MATCH_DIR"] = str(MATCH_DIR)

import brain  # noqa: E402

REQ = {"active": [{"moves": [{"move": "Tackle", "id": "tackle", "pp": 10, "maxpp": 10, "target": "normal"}]}]}


def decide(match, seat, turn):
    brain.decide({"match_id": match, "seat": seat, "turn": turn, "model": "random", "request": REQ, "log": []})


def rows(match):
    return [json.loads(x) for x in (MATCH_DIR / f"{match}.jsonl").read_text().splitlines()]


def test_decision_logged_before_report():
    decide("a", "p1", 3)
    decide("a", "p2", 3)
    brain.fallback({"match_id": "a", "seat": "p1", "turn": 3, "reason": "HttpTimeoutException"})
    dec = {r["seat"]: r for r in rows("a") if not r.get("mod_fallback")}
    assert dec["p1"]["fallback"] and dec["p1"]["replaced_by_mod"]
    assert not dec["p2"]["fallback"] and "replaced_by_mod" not in dec["p2"]
    assert sum(1 for r in rows("a") if r.get("mod_fallback")) == 1


def test_decision_logged_after_report():  # the model answered after the mod gave up
    brain.fallback({"match_id": "b", "seat": "p1", "turn": 5, "reason": "HttpTimeoutException"})
    decide("b", "p1", 5)
    decide("b", "p1", 6)
    dec = [r for r in rows("b") if not r.get("mod_fallback")]
    assert [(r["turn"], r["fallback"]) for r in dec] == [(5, True), (6, False)]


if __name__ == "__main__":
    test_decision_logged_before_report()
    test_decision_logged_after_report()
    print("ok")
