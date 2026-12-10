"""MOD-47: the prompt shows move type/category/power and Pokémon types. Run: python3 brain/test_facts.py"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import brain
from battle import build_messages, legal_options

MOVES = [{"move": "Fire Spin", "id": "firespin", "pp": 15, "maxpp": 15},
         {"move": "Scary Face", "id": "scaryface", "pp": 10, "maxpp": 10},
         {"move": "Flamethrower", "id": "flamethrower", "pp": 12, "maxpp": 15},
         {"move": "Night Shade", "id": "nightshade", "pp": 15, "maxpp": 15}]
REQ = {"active": [{"moves": MOVES}], "side": {"pokemon": [
    {"ident": "p1: Charizard", "details": "Charizard, L50, F", "condition": "153/153", "active": True,
     "baseAbility": "blaze", "moves": ["firespin", "scaryface", "flamethrower", "nightshade"]},
    {"ident": "p1: Blastoise", "details": "Blastoise, L50", "condition": "100/100", "moves": ["surf"]}]}}
LOG = ["|switch|p1a: Charizard|Charizard, L50, F|153/153",
       "|switch|p2a: Snorlax|Snorlax, L50, M|100/100",
       "|move|p2a: Snorlax|High Horsepower|p1a: Charizard", "|move|p2a: Snorlax|Amnesia|p2a: Snorlax",
       "|-damage|p2a: Snorlax|44/100"]
MOVE_DATA = {"firespin": {"type": "Fire", "category": "special", "power": 35},
             "scaryface": {"type": "Normal", "category": "status", "power": 0},
             "flamethrower": {"type": "Fire", "category": "special", "power": 90},
             "nightshade": {"type": "Ghost", "category": "special", "power": 0},
             "surf": {"type": "Water", "category": "special", "power": 90},
             "highhorsepower": {"type": "Ground", "category": "physical", "power": 95},
             "amnesia": {"type": "Psychic", "category": "status", "power": 0}}
TYPES = {"Charizard": ["Fire", "Flying"], "Blastoise": ["Water"], "Snorlax": ["Normal"]}


def text(**extra):
    return build_messages(REQ, LOG, "p1", legal_options(REQ), **extra)[-1]["content"]


def test_exact_lines():
    t = text(move_data=MOVE_DATA, species_types=TYPES)
    assert ("1. Charizard (Fire/Flying), L50, F 153/153 (active) ability: blaze moves: firespin (Fire, special, 35), "
            "scaryface (Normal, status), flamethrower (Fire, special, 90), nightshade (Ghost, special, varies)") in t, t
    assert "2. Blastoise (Water), L50 100/100 moves: surf (Water, special, 90)" in t, t
    assert ("Snorlax (Normal): HP 44/100, moves seen: High Horsepower (Ground, physical, 95), "
            "Amnesia (Psychic, status)") in t, t
    assert "- move 3: Flamethrower (Fire, special, 90 power, 12/15 PP)" in t, t
    assert "- move 2: Scary Face (Normal, status, 10/10 PP)" in t, t
    assert "- move 4: Night Shade (Ghost, special, power varies, 15/15 PP)" in t, t
    assert "- switch 2: Blastoise 100/100" in t, t


def test_unchanged_without_fields():
    old = build_messages(REQ, LOG, "p1", legal_options(REQ))
    assert build_messages(REQ, LOG, "p1", legal_options(REQ), move_data=None, species_types=None) == old
    assert build_messages(REQ, LOG, "p1", legal_options(REQ), move_data={}, species_types={}) == old
    t = old[-1]["content"]
    assert "(Fire" not in t and "special" not in t
    assert "1. Charizard, L50, F 153/153 (active) ability: blaze moves: firespin, scaryface," in t
    assert "Snorlax: HP 44/100, moves seen: High Horsepower, Amnesia" in t


def test_unrevealed_never_appears():
    # The mod sent extra facts (as a buggy or older mod might); the brain prints only what is revealed.
    md = dict(MOVE_DATA, shadowball={"type": "Ghost", "category": "special", "power": 80})
    st = dict(TYPES, Gengar=["Ghost", "Poison"])
    t = text(move_data=md, species_types=st)
    assert "Gengar" not in t and "Poison" not in t and "shadowball" not in t.lower() and "Shadow Ball" not in t


def test_partial_data_falls_back_per_item():
    t = text(move_data={"flamethrower": MOVE_DATA["flamethrower"]}, species_types={"Snorlax": ["Normal"]})
    assert "- move 3: Flamethrower (Fire, special, 90 power, 12/15 PP)" in t
    assert "- move 1: Fire Spin (15/15 PP)" in t
    assert "1. Charizard, L50, F" in t and "Snorlax (Normal): HP" in t


def _decide(**fields):
    body = {"match_id": "facts", "model": "stub", "seat": "p1", "opponent_model": "random", "turn": 3,
            "request": REQ, "log": LOG}
    body.update(fields)
    return body


def test_stub_model_logs_full_prompt_and_picks_first_option(tmp_path=None):
    import tempfile
    brain.MATCH_DIR = Path(tempfile.mkdtemp())
    out = brain.decide(_decide(move_data=MOVE_DATA, species_types=TYPES))
    assert out["choice"] == "move 1" and out["fallback"] is False
    rec = json.loads((brain.MATCH_DIR / "facts.jsonl").read_text().splitlines()[0])
    assert "Charizard (Fire/Flying)" in rec["messages"][-1]["content"]


def test_bad_field_types_are_400():
    for bad in ({"move_data": []}, {"move_data": {"x": 1}}, {"species_types": {"A": "Fire"}},
                {"species_types": {"A": [1]}}, {"species_types": []}):
        try:
            brain.decide(_decide(**bad))
        except brain.BadRequest:
            continue
        raise AssertionError(bad)


def test_prompt_growth_under_40_percent():
    old = " ".join(m["content"] for m in build_messages(REQ, LOG, "p1", legal_options(REQ)))
    new = " ".join(m["content"] for m in build_messages(REQ, LOG, "p1", legal_options(REQ),
                                                        move_data=MOVE_DATA, species_types=TYPES))
    assert len(new) < len(old) * 1.4, (len(old), len(new))


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
