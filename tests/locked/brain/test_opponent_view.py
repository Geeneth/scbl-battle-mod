"""Locked: pins invariant 1 (revealed-only information) for brain/battle.py (MOD-11).

Run from the repo root: python3 tests/locked/brain/test_opponent_view.py
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "brain"))

from battle import build_messages, legal_options, opponent_view

# The opponent's full team is Snorlax, Gengar and Dragonite; only Snorlax and Gengar are ever sent out.
LOG = ["|switch|p1a: Charizard|Charizard, L50, M|100/100",
       "|switch|p2a: Snorlax|Snorlax, L50, M|100/100",
       "|move|p2a: Snorlax|Body Slam|p1a: Charizard",
       "|-damage|p1a: Charizard|60/100",
       "|move|p1a: Charizard|Flamethrower|p2a: Snorlax",
       "|-damage|p2a: Snorlax|0 fnt",
       "|faint|p2a: Snorlax",
       "|drag|p2a: Gengar|Gengar, L50, F|100/100",
       "|-damage|p2a: Dragonite|50/100"]  # malformed: never switched in, must stay hidden

SIDE = {"pokemon": [{"ident": "p1: Charizard", "details": "Charizard, L50, M", "condition": "60/100", "active": True,
                     "moves": ["flamethrower"]},
                    {"ident": "p1: Blastoise", "details": "Blastoise, L50, M", "condition": "100/100", "active": False}]}
REQ = {"active": [{"moves": [{"move": "Flamethrower", "id": "flamethrower", "pp": 15, "maxpp": 15, "disabled": False}]}],
       "side": SIDE}


def test_only_revealed_opponents():
    assert set(opponent_view(LOG, "p1")) == {"Snorlax", "Gengar"}


def test_own_mons_not_in_opponent_view():
    v = opponent_view(LOG, "p1")
    assert "Charizard" not in v and "Blastoise" not in v
    assert set(opponent_view(LOG, "p2")) == {"Charizard"}


def test_unrevealed_opponent_absent_from_prompt():
    log = LOG[:-1]  # no line at all mentions Dragonite
    msgs = build_messages(REQ, log, "p1", legal_options(REQ))
    text = "\n".join(m["content"] for m in msgs)
    assert "Dragonite" not in text
    assert "Snorlax" in text and "Gengar" in text
    assert "Dragonite" not in opponent_view(LOG, "p1")


def test_prompt_asks_for_json_choice_and_lists_every_option():
    options = legal_options(REQ)
    msgs = build_messages(REQ, LOG, "p1", options)
    assert msgs[0]["role"] == "system" and '"choice"' in msgs[0]["content"]
    for choice, label in options:
        assert f"{choice}: {label}" in msgs[-1]["content"]


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
