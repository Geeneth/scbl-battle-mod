"""Locked: pins invariant 2 (every applied choice is legal) for brain/battle.py (MOD-10).

Run from the repo root: python3 tests/locked/brain/test_legal_options.py
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "brain"))

from battle import legal_options, parse_choice


def mon(name, active=False, cond="100/100"):
    return {"ident": f"p1: {name}", "details": f"{name}, L50", "condition": cond, "active": active}


MOVES = [{"move": "Fire Spin", "id": "firespin", "pp": 15, "maxpp": 15, "disabled": False},
         {"move": "Flamethrower", "id": "flamethrower", "pp": 0, "maxpp": 15, "disabled": False},
         {"move": "Slash", "id": "slash", "pp": 20, "maxpp": 20, "disabled": True}]
SIDE = {"pokemon": [mon("Charizard", True), mon("Blastoise"), mon("Venusaur", cond="0 fnt"), mon("Pikachu", cond="12/95 par")]}


def choices(req):
    return [c for c, _ in legal_options(req)]


def test_normal_turn_excludes_fainted_active_and_unusable_moves():
    assert choices({"active": [{"moves": MOVES}], "side": SIDE}) == ["move 1", "switch 2", "switch 4"]


def test_trapped_offers_no_switches():
    assert choices({"active": [{"moves": MOVES, "trapped": True}], "side": SIDE}) == ["move 1"]
    assert choices({"active": [{"moves": MOVES, "maybeTrapped": True}], "side": SIDE}) == ["move 1"]


def test_force_switch_offers_only_switches():
    assert choices({"forceSwitch": [True], "active": [{"moves": MOVES}], "side": SIDE}) == ["switch 2", "switch 4"]


def test_wait_offers_nothing():
    assert legal_options({"wait": True, "side": SIDE}) == []


def test_struggle_is_legal_as_move_1():
    struggle = {"move": "Struggle", "id": "struggle", "pp": 1, "maxpp": 1, "disabled": False}
    assert "move 1" in choices({"active": [{"moves": [struggle]}], "side": SIDE})
    assert "move 1" in choices({"active": [{"moves": [{"move": "Struggle", "id": "struggle"}]}], "side": SIDE})


def test_no_gimmick_choices():
    req = {"active": [{"moves": MOVES, "canTerastallize": "Fire", "canMegaEvo": True, "canDynamax": True,
                       "canZMove": [{"move": "Inferno Overdrive"}]}], "side": SIDE}
    for c in choices(req):
        verb, n = c.split(" ")
        assert verb in ("move", "switch") and n.isdigit(), c


def test_parse_choice():
    legal = ["move 1", "switch 2"]
    assert parse_choice('{"choice": "move 1", "reasoning": "x"}', legal) == "move 1"
    assert parse_choice('I will attack. {"choice": "move 1"} Good luck!', legal) == "move 1"
    assert parse_choice('Sure!\n```json\n{"choice": "Switch 2"}\n```', legal) == "switch 2"
    assert parse_choice('{"choice": "MOVE  1"}', legal) == "move 1"
    assert parse_choice('{"choice": "move 3"}', legal) is None
    assert parse_choice('{"choice": "move 1 terastallize"}', legal) is None
    assert parse_choice('no json here', legal) is None


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
