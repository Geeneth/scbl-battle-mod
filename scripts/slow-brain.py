"""Smoke-test brain: the real brain, except seat p1 answers turn BRAIN_SLOW_TURN (default 2) late (BRAIN_SLOW_S seconds), once per match.
Used only by scripts/smoke-match.sh to make the mod's own timeout fire against a LIVE brain."""
import os, sys, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "brain"))
import brain

_real, _slowed = brain.decide, set()

def slow_decide(body):
    key = body.get("match_id")
    if body.get("seat") == "p1" and body.get("turn") == int(os.environ.get("BRAIN_SLOW_TURN", "2")) and key not in _slowed:
        _slowed.add(key)
        time.sleep(float(os.environ.get("BRAIN_SLOW_S", "5")))
    return _real(body)

brain.decide = slow_decide
brain.main()
