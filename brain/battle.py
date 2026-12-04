"""Battle logic for the brain: which choices are legal, and reading a model's reply.

Pure functions over a Showdown request dict; no I/O. Gen 9 singles only, so a choice is
always "move N" or "switch N" and never carries a gimmick (Tera, Mega, Dynamax, Z).
"""
import json
import re


def _usable(move: dict) -> bool:
    # Showdown omits pp for Struggle and some locked moves; only a known 0 means out of PP.
    return not move.get("disabled") and move.get("pp", 1) > 0


def _move_label(move: dict) -> str:
    parts = []
    for key in ("type", "category"):
        if move.get(key):
            parts.append(str(move[key]))
    if move.get("basePower"):
        parts.append(f"{move['basePower']} power")
    if "pp" in move and "maxpp" in move:
        parts.append(f"{move['pp']}/{move['maxpp']} PP")
    name = move.get("move") or move.get("id", "?")
    return f"{name} ({', '.join(parts)})" if parts else name


def _switch_label(mon: dict) -> str:
    species = mon.get("details", mon.get("ident", "?")).split(",")[0]
    return f"{species} {mon.get('condition', '')}".strip()


def _switches(request: dict) -> list[tuple[str, str]]:
    out = []
    for i, mon in enumerate(request.get("side", {}).get("pokemon", []), start=1):
        if mon.get("active") or str(mon.get("condition", "")).endswith(" fnt"):
            continue
        out.append((f"switch {i}", _switch_label(mon)))
    return out


def legal_options(request: dict) -> list[tuple[str, str]]:
    """Every legal (choice, label) for this request, moves first. [] for a wait request."""
    if request.get("wait") or request.get("teamPreview"):
        return []
    if any(request.get("forceSwitch") or []):
        return _switches(request)
    active = (request.get("active") or [{}])[0]
    moves = [(f"move {i}", _move_label(m))
             for i, m in enumerate(active.get("moves", []), start=1) if _usable(m)]
    trapped = active.get("trapped") or active.get("maybeTrapped")
    return moves + ([] if trapped else _switches(request))


def _first_object(text: str) -> dict | None:
    decoder = json.JSONDecoder(strict=False)  # tolerate raw tabs/newlines in strings
    for m in re.finditer(r"\{", text):
        try:
            obj, _ = decoder.raw_decode(text, m.start())
        except ValueError:
            continue
        if isinstance(obj, dict):
            return obj
    return None


def parse_choice(text: str, legal: list[str]) -> str | None:
    """The legal choice named by the first JSON object in text, normalized; else None."""
    if not isinstance(text, str):
        return None
    obj = _first_object(text)
    if obj is None or not isinstance(obj.get("choice"), str):
        return None
    choice = " ".join(obj["choice"].lower().split())
    return choice if choice in legal else None
