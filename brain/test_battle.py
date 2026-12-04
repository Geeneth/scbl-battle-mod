"""Tests for brain/battle.py: legal options and reply parsing. Run: python3 brain/test_battle.py"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from battle import build_messages, legal_options, opponent_view, parse_choice

MON = lambda name, active=False, cond="100/100": {"ident": f"p1: {name}", "details": f"{name}, L50", "condition": cond, "active": active}
MOVES = [{"move": "Fire Spin", "id": "firespin", "pp": 15, "maxpp": 15, "disabled": False},
         {"move": "Flamethrower", "id": "flamethrower", "pp": 0, "maxpp": 15, "disabled": False},
         {"move": "Slash", "id": "slash", "pp": 20, "maxpp": 20, "disabled": True}]
SIDE = {"pokemon": [MON("Charizard", True), MON("Blastoise"), MON("Venusaur", cond="0 fnt")]}


def test_normal_turn():        # usable moves + healthy bench only
    assert [c for c, _ in legal_options({"active": [{"moves": MOVES}], "side": SIDE})] == ["move 1", "switch 2"]


def test_force_switch():       # switches only
    assert [c for c, _ in legal_options({"forceSwitch": [True], "side": SIDE})] == ["switch 2"]


def test_trapped():            # Review Focus 4
    assert [c for c, _ in legal_options({"active": [{"moves": MOVES, "trapped": True}], "side": SIDE})] == ["move 1"]


def test_maybe_trapped():
    assert [c for c, _ in legal_options({"active": [{"moves": MOVES, "maybeTrapped": True}], "side": SIDE})] == ["move 1"]


def test_struggle():           # Review Focus 5
    req = {"active": [{"moves": [{"move": "Struggle", "id": "struggle", "pp": 1, "maxpp": 1, "disabled": False}]}], "side": SIDE}
    assert "move 1" in [c for c, _ in legal_options(req)]


def test_struggle_without_pp_fields():
    # Showdown sometimes sends Struggle with no pp/maxpp at all; it must still be legal.
    req = {"active": [{"moves": [{"move": "Struggle", "id": "struggle", "target": "randomNormal"}]}], "side": SIDE}
    assert [c for c, _ in legal_options(req)] == ["move 1", "switch 2"]


def test_wait():
    assert legal_options({"wait": True, "side": SIDE}) == []


def test_labels():
    opts = dict(legal_options({"active": [{"moves": MOVES}], "side": SIDE}))
    assert opts["move 1"] == "Fire Spin (15/15 PP)"
    assert opts["switch 2"] == "Blastoise 100/100"
    typed = [{"move": "Flamethrower", "id": "flamethrower", "pp": 15, "maxpp": 15, "disabled": False,
              "type": "Fire", "category": "Special", "basePower": 90}]
    opts = dict(legal_options({"active": [{"moves": typed}], "side": SIDE}))
    assert opts["move 1"] == "Flamethrower (Fire, Special, 90 power, 15/15 PP)"


def test_no_gimmicks():
    req = {"active": [{"moves": MOVES, "canTerastallize": "Fire", "canMegaEvo": True, "canDynamax": True,
                       "canZMove": [{"move": "Inferno Overdrive"}]}], "side": SIDE}
    for choice, _ in legal_options(req):
        assert choice.split()[0] in ("move", "switch") and len(choice.split()) == 2, choice


def test_parse():              # Review Focus 2
    legal = ["move 1", "switch 2"]
    assert parse_choice('{"choice": "move 1", "reasoning": "x"}', legal) == "move 1"
    assert parse_choice('Sure!\n```json\n{"choice": "Switch 2"}\n```', legal) == "switch 2"
    assert parse_choice('{"choice": "move 3"}', legal) is None
    assert parse_choice('no json here', legal) is None


def test_parse_odd_input():
    legal = ["move 1", "switch 2"]
    assert parse_choice('{"choice": "  MOVE   1 "}', legal) == "move 1"
    assert parse_choice('{"choice": "Move\t1"}', legal) == "move 1"
    assert parse_choice('{"choice": 1}', legal) is None
    assert parse_choice('{"choice": "move 1"', legal) is None
    assert parse_choice('{not json}', legal) is None
    assert parse_choice('', legal) is None
    assert parse_choice(None, legal) is None
    assert parse_choice('{"choice": "move 1 terastallize"}', legal) is None


LOG = ["|switch|p2a: Snorlax|Snorlax, L50, M|100/100", "|move|p2a: Snorlax|Amnesia|p2a: Snorlax",
       "|-damage|p2a: Snorlax|85/100|[from] move: Fire Spin", "|-status|p2a: Snorlax|brn",
       "|switch|p2a: Gengar|Gengar, L50, M|100/100"]


def test_opponent_view():
    v = opponent_view(LOG, "p1")
    assert v["Snorlax"] == {"hp": "85/100", "status": "brn", "fainted": False, "moves": ["Amnesia"]}
    assert set(v) == {"Snorlax", "Gengar"}        # only revealed Pokémon


def test_opponent_view_updates():
    log = ["|switch|p1a: Charizard|Charizard, L50|100/100",
           "|switch|p2a: Sparky|Pikachu, L50, F|100/100 par",
           "|-damage|p2a: Sparky|40/100 par", "|-curestatus|p2a: Sparky|par|[msg]",
           "|-heal|p2a: Sparky|55/100|[from] item: Leftovers",
           "|move|p2a: Sparky|Thunderbolt|p1a: Charizard", "|move|p2a: Sparky|Thunderbolt|p1a: Charizard",
           "|-damage|p2a: Sparky|0 fnt", "|faint|p2a: Sparky",
           "|-damage|p2a: Ghost|50/100"]       # never switched in: ignored
    v = opponent_view(log, "p1")
    assert v == {"Pikachu": {"hp": "0", "status": None, "fainted": True, "moves": ["Thunderbolt"]}}
    assert set(opponent_view(log, "p2")) == {"Charizard"}


def test_messages_list_every_option_and_format():
    req = {"active": [{"moves": MOVES}], "side": SIDE}
    msgs = build_messages(req, LOG, "p1", legal_options(req))
    text = msgs[-1]["content"]
    assert "move 1" in text and "switch 2" in text and "Snorlax" in text and '"choice"' in msgs[0]["content"]
    assert [m["role"] for m in msgs] == ["system", "user"]
    assert "Charizard" in text and "Blastoise" in text   # own team


def test_messages_last_60_log_lines():
    log = [f"|-message|line {i}" for i in range(100)]
    req = {"active": [{"moves": MOVES}], "side": SIDE}
    text = build_messages(req, log, "p1", legal_options(req))[-1]["content"]
    assert "line 99" in text and "line 40" in text and "line 39" not in text

def test_revival_blessing_offers_only_fainted_bench():
    # MOD-19: the request Showdown sends after Pawmot uses Revival Blessing.
    req = {"forceSwitch": [True], "side": {"pokemon": [
        {"ident": "p1: Pawmot", "details": "Pawmot, L50", "condition": "100/100", "active": True, "reviving": True},
        {"ident": "p1: Snorlax", "details": "Snorlax, L50", "condition": "0 fnt"},
        {"ident": "p1: Gengar", "details": "Gengar, L50", "condition": "50/100"}]}}
    opts = legal_options(req)
    assert [c for c, _ in opts] == ["switch 2"], opts
    assert "Snorlax" in opts[0][1] and "fainted" in opts[0][1]
    req["side"]["pokemon"][0]["reviving"] = False  # an ordinary forced switch still skips the fainted
    assert [c for c, _ in legal_options(req)] == ["switch 3"]


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
