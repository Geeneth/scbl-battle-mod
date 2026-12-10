"""MOD-48: the prompt shows move display names; ids and indexes stay everywhere else. Run: python3 brain/test_move_names.py"""
import copy
import json
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import brain
import test_facts as tf
from battle import build_messages, legal_options, move_aliases, parse_choice

# The real mod sends ids in the request's "move" field; the display name only comes from move_data.
REQ = copy.deepcopy(tf.REQ)
for m in REQ["active"][0]["moves"]:
    m["move"] = m["id"]
NAMES = {"firespin": "Fire Spin", "scaryface": "Scary Face", "flamethrower": "Flamethrower",
         "nightshade": "Night Shade", "surf": "Surf", "highhorsepower": "High Horsepower", "amnesia": "Amnesia"}
DATA = {k: {**v, "name": NAMES[k]} for k, v in tf.MOVE_DATA.items()}
OPTS = legal_options(REQ)


def prompt(move_data):
    return build_messages(REQ, tf.LOG, "p1", OPTS, move_data=move_data, species_types=tf.TYPES)[-1]["content"]


def test_exact_lines_with_names():
    t = prompt(DATA)
    assert ("1. Charizard (Fire/Flying), L50, F 153/153 (active) ability: blaze moves: Fire Spin (Fire, special, 35), "
            "Scary Face (Normal, status), Flamethrower (Fire, special, 90), Night Shade (Ghost, special, varies)") in t, t
    assert "- move 1: Fire Spin (Fire, special, 35 power, 15/15 PP)" in t, t
    assert "- move 4: Night Shade (Ghost, special, power varies, 15/15 PP)" in t, t
    assert "Snorlax (Normal): HP 44/100, moves seen: High Horsepower (Ground, physical, 95), Amnesia (Psychic, status)" in t, t
    assert "firespin" not in t and "scaryface" not in t, t


def test_name_without_other_facts():
    t = prompt({k: {"name": v} for k, v in NAMES.items()})
    assert "moves: Fire Spin, Scary Face, Flamethrower, Night Shade" in t, t
    assert "- move 1: Fire Spin" in t and "firespin" not in t, t


def test_no_names_is_todays_prompt():
    plain = {k: {x: y for x, y in v.items() if x != "name"} for k, v in DATA.items()}
    assert prompt(plain) == build_messages(REQ, tf.LOG, "p1", OPTS, move_data=tf.MOVE_DATA,
                                           species_types=tf.TYPES)[-1]["content"]
    old = build_messages(REQ, tf.LOG, "p1", OPTS)
    assert build_messages(REQ, tf.LOG, "p1", OPTS, move_data=None, species_types=None) == old
    assert "moves: firespin, scaryface" in old[-1]["content"]


def test_old_id_and_display_name_replies_map_to_same_option():
    legal = [c for c, _ in OPTS]
    al = move_aliases(REQ, OPTS, DATA)
    for reply in ("move 1", "firespin", "Fire Spin", "move firespin", "move Fire Spin", "FIRE SPIN"):
        assert parse_choice(json.dumps({"choice": reply}), legal, al) == "move 1", reply
    assert parse_choice('{"choice": "Night Shade"}', legal, al) == "move 4"
    assert parse_choice('{"choice": "Surf"}', legal, al) is None  # not a legal option
    assert parse_choice('{"choice": "Fire Spin"}', legal) is None  # no aliases: exactly as before


def test_aliases_never_widen_legality():
    req = copy.deepcopy(REQ)
    req["active"][0]["moves"][0]["disabled"] = True
    opts = legal_options(req)
    legal = [c for c, _ in opts]
    al = move_aliases(req, opts, DATA)
    assert parse_choice('{"choice": "Fire Spin"}', legal, al) is None
    assert parse_choice('{"choice": "Scary Face"}', legal, al) == "move 2"


def test_log_keeps_ids_and_indexes():
    brain.MATCH_DIR = Path(tempfile.mkdtemp())
    body = {"match_id": "names", "model": "stub", "seat": "p1", "opponent_model": "random", "turn": 3,
            "request": REQ, "log": tf.LOG, "move_data": DATA, "species_types": tf.TYPES}
    out = brain.decide(body)
    assert out["choice"] == "move 1"
    rec = json.loads((brain.MATCH_DIR / "names.jsonl").read_text().splitlines()[0])
    assert rec["choice"] == "move 1"
    assert [c for c, _ in rec["options"]][:4] == ["move 1", "move 2", "move 3", "move 4"]
    assert "Fire Spin" in rec["messages"][-1]["content"]


def test_bad_name_type_is_400():
    try:
        brain.decide({"model": "stub", "seat": "p1", "request": REQ, "log": [],
                      "move_data": {"firespin": {"type": "Fire", "category": "special", "power": 35, "name": 5}}})
    except brain.BadRequest:
        return
    raise AssertionError("name must be a string")


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
