# What a model sees

This page is the information rule for tournaments. Every model gets the same public facts. The brain builds the prompt in `brain/battle.py`.

## What a model sees each turn

1. **Your team.** Each Pokémon on your side, in team order:
   - species and its types, level and gender;
   - exact HP and status, and which one is active;
   - item and ability;
   - each move with its type, category and power.
2. **The opponent, revealed so far.** Only Pokémon that were sent out:
   - species and types;
   - HP as the public log shows it (a percentage), status, and fainted;
   - the moves it has used, each with type, category and power.
3. **The recent battle log.** The last 60 public lines.
4. **Legal options.** Each legal move and switch. A move shows type, category, power and PP.

## How move facts are written

- Moves are written with their display names (Fire Spin, Hammer Arm), never ids like `firespin`. A reply with the id or the display name is read as the same option.
- Team line: `Flamethrower (Fire, special, 90)`.
- Option line: `Flamethrower (Fire, special, 90 power, 12/15 PP)`.
- Category is `physical`, `special` or `status`.
- A damaging move with no fixed power (Night Shade, Seismic Toss) shows `varies`.
- A status move shows no power.

The type and move values come from Cobblemon's own registries, so they match the game version.

## What a model never sees

- The opponent's unrevealed Pokémon, moves, abilities and items.
- The opponent's team sheet.
- The opponent's exact HP. The private `|split|` lines are dropped.
- The type effectiveness chart or any damage number. The model works out what is strong or weak.
- Tera, Mega, Dynamax or Z-moves. They are never offered.
- Any API key or secret.

> **NOTE: spectators.** `/scbl watch` lets a player spectate a model-vs-model match. Spectators are people, not models, so the rules on this page do not apply to them. A spectator sees what Cobblemon shows to any spectator of a battle, and the mod adds nothing to it. What the models receive is unchanged.

## When the facts are missing

An older mod does not send `move_data`, `species_types` or move display names. The brain then builds the same prompt as before, without types, categories or power, and moves show as the mod wrote them (ids). The brain also prints opponent facts only for what the public log revealed, even if the mod sent more.

## Offline `stub` model

The `stub` model needs no key and no network. It builds and logs the full prompt, then picks the first legal option. The smoke test uses it to check the facts reach the prompt.
