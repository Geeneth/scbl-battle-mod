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
    team = request.get("side", {}).get("pokemon", [])
    # Revival Blessing: the active Pokémon is "reviving", so Showdown only accepts a fainted one.
    reviving = any(mon.get("active") and mon.get("reviving") for mon in team)
    out = []
    for i, mon in enumerate(team, start=1):
        fainted = str(mon.get("condition", "")).endswith(" fnt")
        if mon.get("active") or fainted != reviving:
            continue
        label = _switch_label(mon) + (" (fainted, revive it)" if fainted else "")
        out.append((f"switch {i}", label))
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


def parse_choice(text: str, legal: list[str], aliases: dict[str, str] | None = None) -> str | None:
    """The legal choice named by the first JSON object in text, normalized; else None.

    aliases maps other spellings of a legal option (a move id or display name) to that option."""
    if not isinstance(text, str):
        return None
    obj = _first_object(text)
    if obj is None or not isinstance(obj.get("choice"), str):
        return None
    choice = " ".join(obj["choice"].lower().split())
    if choice not in legal and aliases:
        choice = aliases.get(choice) or aliases.get(_to_id(choice)) or choice
    return choice if choice in legal else None


_IDENT = re.compile(r"^(p[1-4])[a-z]?: (.+)$")


def _split_condition(cond: str) -> tuple[str, str | None]:
    """'85/100 brn' -> ('85/100', 'brn'); '0 fnt' -> ('0', 'fnt'); '100/100' -> ('100/100', None)."""
    parts = cond.split()
    return (parts[0] if parts else "", parts[1] if len(parts) > 1 else None)


def opponent_view(log: list[str], seat: str) -> dict[str, dict]:
    """What the public log has revealed about the other seat's Pokémon, keyed by species.

    Only Pokémon seen in a |switch| or |drag| line appear, so unrevealed ones never do.
    """
    view: dict[str, dict] = {}
    names: dict[str, str] = {}  # in-battle name (may be a nickname) -> species
    for line in log:
        parts = line.split("|")
        if len(parts) < 3:
            continue
        kind, m = parts[1], _IDENT.match(parts[2])
        if not m or m.group(1) == seat:
            continue
        name = m.group(2)
        if kind in ("switch", "drag") and len(parts) >= 5:
            species = parts[3].split(",")[0]
            names[name] = species
            hp, status = _split_condition(parts[4])
            mon = view.setdefault(species, {"hp": hp, "status": None, "fainted": False, "moves": []})
            mon["hp"], mon["fainted"] = hp, status == "fnt"
            mon["status"] = None if status == "fnt" else status
            continue
        mon = view.get(names.get(name, ""))
        if mon is None:
            continue  # never sent out: stays hidden
        if kind in ("-damage", "-heal") and len(parts) >= 4:
            hp, status = _split_condition(parts[3])
            mon["hp"] = hp
            if status == "fnt":
                mon["fainted"] = True
            elif status:
                mon["status"] = status
        elif kind == "-status" and len(parts) >= 4:
            mon["status"] = parts[3]
        elif kind == "-curestatus":
            mon["status"] = None
        elif kind == "faint":
            mon["fainted"] = True
        elif kind == "move" and len(parts) >= 4 and parts[3] not in mon["moves"]:
            mon["moves"].append(parts[3])
    return view


_PUBLIC_COMMANDS = {
    "switch", "drag", "move", "turn", "faint", "win", "tie", "player", "teamsize", "gen",
    "start", "upkeep", "detailschange", "replace", "cant", "swap", "rule", "tier",
}


def public_log(log: list[str], seat: str) -> list[str]:
    """Defense in depth (the mod already filters): keep only public protocol lines, like Choices.publicLog.

    Drops |split| lines and the exact-HP line after each, |poke|, |request|, |t:| and anything not on the allowlist.
    """
    out: list[str] = []
    skip_next = False
    for line in log:
        if skip_next:
            skip_next = False
            continue
        if not line.startswith("|"):
            continue
        cmd = line.split("|", 2)[1]
        if cmd == "split":
            skip_next = True
        elif cmd.startswith("-") or cmd in _PUBLIC_COMMANDS or (cmd == "pp_update" and line.startswith(f"|pp_update|{seat}:")):
            out.append(line)
    return out


SYSTEM_PROMPT = (
    "You are playing a Pokémon Gen 9 singles battle (one active Pokémon per side, no Tera, Mega, "
    "Dynamax or Z-moves). Each turn you get your team, what is known about the opponent, the recent "
    "battle log and the list of legal options. Pick exactly one option.\n"
    'Reply with only JSON: {"choice": "<one option, e.g. move 1 or switch 2>", '
    '"reasoning": "<1-3 sentences>"}'
)


def _to_id(name: str) -> str:
    return re.sub(r"[^a-z0-9]", "", str(name).lower())


def _display(move_data: dict | None, name: str) -> str:
    """The mod's display name for a move ("Fire Spin"), or name itself when the mod sent none."""
    d = (move_data or {}).get(_to_id(name))
    n = d.get("name") if isinstance(d, dict) else None
    return n if isinstance(n, str) and n.strip() else name


def move_aliases(req: dict, options: list[tuple[str, str]], move_data: dict | None) -> dict[str, str]:
    """Other spellings of each legal move option (id, display name, 'move <either>') -> 'move N'.

    A spelling shared by two legal moves is dropped, so an alias never guesses between options."""
    moves = ((req.get("active") or [{}])[0]).get("moves", [])
    found: dict[str, set[str]] = {}
    for choice, _ in options:
        kind, _, n = choice.partition(" ")
        if kind != "move" or not n.isdigit() or not 0 < int(n) <= len(moves):
            continue
        m = moves[int(n) - 1]
        raw = m.get("id") or m.get("move", "")
        for spelling in (raw, m.get("move"), _display(move_data, raw)):
            if spelling:
                found.setdefault(_to_id(spelling), set()).add(choice)
    out = {}
    for key, choices in found.items():
        if len(choices) == 1 and key:
            (c,) = choices
            out[key] = out["move" + key] = c
    return out


def _facts(move_data: dict | None, name: str) -> tuple[str, str, object] | None:
    """(type, category, power) for a move, or None when the mod sent nothing usable for it."""
    d = (move_data or {}).get(_to_id(name))
    if not isinstance(d, dict) or not d.get("type") or not d.get("category"):
        return None
    return str(d["type"]), str(d["category"]).lower(), d.get("power")


def _power(category: str, power, tail: str) -> list[str]:
    """['90'] / ['90 power'] for a damaging move, ['varies'] / ['power varies'] when it has no fixed power, [] for status."""
    if category == "status":
        return []
    if isinstance(power, (int, float)) and not isinstance(power, bool) and power > 0:
        return [f"{power:g}{tail}"]
    return ["varies" if not tail else "power varies"]


def _move_text(move_data: dict | None, name: str) -> str:
    shown = _display(move_data, name)
    f = _facts(move_data, name)
    if f is None:
        return shown
    return f"{shown} ({', '.join([f[0], f[1], *_power(f[1], f[2], '')])})"


def _types_text(species_types: dict | None, species: str) -> str:
    t = (species_types or {}).get(species)
    return f" ({'/'.join(map(str, t))})" if isinstance(t, list) and t else ""


def _own_team(req: dict, move_data: dict | None = None, species_types: dict | None = None) -> list[str]:
    lines = []
    for i, mon in enumerate(req.get("side", {}).get("pokemon", []), start=1):
        details = mon.get("details", mon.get("ident", "?"))
        species, comma, rest = details.partition(",")
        bits = [f"{i}. {species}{_types_text(species_types, species)}{comma}{rest}", mon.get("condition", "")]
        if mon.get("active"):
            bits.append("(active)")
        if mon.get("item"):
            bits.append(f"item: {mon['item']}")
        if mon.get("ability") or mon.get("baseAbility"):
            bits.append(f"ability: {mon.get('ability') or mon.get('baseAbility')}")
        if mon.get("moves"):
            bits.append(f"moves: {', '.join(_move_text(move_data, m) for m in mon['moves'])}")
        lines.append(" ".join(b for b in bits if b))
    return lines


def _opponent_lines(view: dict[str, dict], move_data: dict | None = None,
                    species_types: dict | None = None) -> list[str]:
    lines = []
    for species, mon in view.items():
        state = "fainted" if mon["fainted"] else f"HP {mon['hp']}" + (f" {mon['status']}" if mon["status"] else "")
        moves = f", moves seen: {', '.join(_move_text(move_data, m) for m in mon['moves'])}" if mon["moves"] else ""
        lines.append(f"{species}{_types_text(species_types, species)}: {state}{moves}")
    return lines or ["(nothing revealed yet)"]


def _option_label(req: dict, choice: str, label: str, move_data: dict | None) -> str:
    """A move option with the mod's type/category/power facts; every other option is unchanged."""
    kind, _, n = choice.partition(" ")
    moves = ((req.get("active") or [{}])[0]).get("moves", [])
    if kind != "move" or not n.isdigit() or not 0 < int(n) <= len(moves):
        return label
    m = moves[int(n) - 1]
    raw = m.get("id") or m.get("move", "")
    shown = _display(move_data, raw)
    f = _facts(move_data, raw)
    if f is None:
        return label if shown == raw else label.replace(str(m.get("move") or raw), shown, 1)
    parts = [f[0], f[1], *_power(f[1], f[2], " power")]
    if "pp" in m and "maxpp" in m:
        parts.append(f"{m['pp']}/{m['maxpp']} PP")
    return f"{shown if shown != raw else (m.get('move') or m.get('id', '?'))} ({', '.join(parts)})"


def build_messages(req: dict, log: list[str], seat: str, options: list[tuple[str, str]],
                   move_data: dict | None = None, species_types: dict | None = None) -> list[dict]:
    """OpenAI-style chat messages (system + user) for one decision.

    move_data / species_types come from the mod (MOD-47). Opponent facts are looked up only for what the
    public log revealed, so extra entries for hidden Pokémon or moves are never printed. Without them the
    prompt is the same as before.
    """
    log = public_log(log, seat)
    user = "\n".join([
        "Your team:", *_own_team(req, move_data, species_types), "",
        "Opponent (revealed so far):", *_opponent_lines(opponent_view(log, seat), move_data, species_types), "",
        "Recent battle log:", *(log[-60:] or ["(empty)"]), "",
        "Legal options:", *(f"- {choice}: {_option_label(req, choice, label, move_data)}" for choice, label in options), "",
        'Answer with only the JSON object, using the option text (like "move 1") as the choice.',
    ])
    return [{"role": "system", "content": SYSTEM_PROMPT}, {"role": "user", "content": user}]
