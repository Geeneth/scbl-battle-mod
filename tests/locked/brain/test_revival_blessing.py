"""Locked: pins invariant 2 (every applied choice is legal) for Revival Blessing (MOD-19).

When the active Pokémon has "reviving": true, Showdown only accepts a switch to a fainted
Pokémon, so legal_options must offer exactly the fainted bench Pokémon.

Run from the repo root: python3 tests/locked/brain/test_revival_blessing.py
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "brain"))

from battle import legal_options


def mon(name, cond="100/100", **extra):
    return {"ident": f"p1: {name}", "details": f"{name}, L50", "condition": cond, **extra}


def choices(req):
    return [c for c, _ in legal_options(req)]


def test_reviving_offers_only_fainted_bench():
    side = {"pokemon": [mon("Pawmot", active=True, reviving=True), mon("Snorlax", "0 fnt"), mon("Gengar", "50/100")]}
    assert choices({"forceSwitch": [True], "side": side}) == ["switch 2"]


def test_reviving_offers_every_fainted_bench_and_no_healthy():
    side = {"pokemon": [mon("Pawmot", active=True, reviving=True), mon("Gengar", "50/100"),
                        mon("Snorlax", "0 fnt"), mon("Lapras", "0 fnt"), mon("Pikachu", "12/95 par")]}
    assert choices({"forceSwitch": [True], "side": side}) == ["switch 3", "switch 4"]


def test_plain_force_switch_still_skips_fainted():
    side = {"pokemon": [mon("Pawmot", "0 fnt", active=True), mon("Snorlax", "0 fnt"), mon("Gengar", "50/100")]}
    assert choices({"forceSwitch": [True], "side": side}) == ["switch 3"]


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_") and callable(fn):
            fn()
    print("ok")
