# Radahn Festival - handoff

Author: Macronis. Folia/Canvas 26.1.2, Java 25. Package `dev.macronis.radahn`.
Build: `./gradlew build` (JDK 25) -> `build/libs/RadahnFestival-0.1.0.jar`.

## Where it stands
Layers 0-6 of PLAN.md are done and compile. **Nothing has been tested on a live server yet.**

| Layer | State |
|---|---|
| 0 Skeleton | done |
| 1 Data & keys (SQLite/MariaDB, first free key, Vault buy) | done |
| 2 Arena setup, stands zone, spectators | done |
| 3 Regeneration (snapshot + budgeted restore) | done |
| 4 Festival core (start/queue/fight/loot/stop) | done |
| 5 Cinematics (sky pull, signing title, chains, blast) | done |
| 6 Combat & death (armor to killer, sword death, chain rip-off, ban ritual) | done |
| 7 Victory polish | **todo** |
| 8 Menu & polish | **todo** |

## Admin setup, in order
1. `/radahn wand`, left/right click corners -> `/radahn arena create <name>` then `setzone`.
2. Select the inner pit -> `/radahn arena noleave <name>`.
3. Select the stands (inside the zone, not touching the pit) -> `/radahn arena stands <name>`.
4. Stand on each entry point -> `/radahn arena addspawn <name>` (20 of them).
5. Stand in the stands -> `/radahn arena addstandspawn <name>` (a few).
6. With the arena clean: `/radahn arena snapshot <name>`.
7. `/radahn arena info <name>` must show no problems. `/radahn admin` toggles the coloured outlines.
8. `/radahn start [arena]`, `/radahn stop`, `/radahn ban <player> [reason]`, `/radahn unban <player>`.

## Code map
- `festival/FestivalService` - the whole loop on a 1s global clock: QUEUE -> GATHERING -> COUNTDOWN -> FIGHTING -> LOOTING -> ENDING.
- `festival/FighterListener` - NoLeaveZone bounce, mirrored pearls, freeze before the blast, command lock, death/respawn/quit, armor to killer.
- `festival/cinematic/` - SkyPull, Signing, Chains, Deaths (sword + Mannequin rip), BanRitual.
- `spectate/` - stands zone, spyglass, peace rules, cage until /leave.
- `regen/` - snapshots in `snapshots/<arena>.snap`, restore only changed blocks.
- `session/` - stash files in `stash/` bring people home after crashes or relogs.

## Layer 7 (next)
- Replace the loot actionbar in `FestivalService.tickLooting` with a boss bar.
- Top 3 in chat with player heads (MiniMessage `<head:name>` if the server's Adventure supports it, else head-glyph fallback).
- `/radahn stats [player]`, `/radahn top` (ProfileRepository.top already exists).

## Layer 8
- `/radahn` GUI: join/leave queue, watch, keys, buy keys, stats, top, how it works.
- PlaceholderAPI expansion, README, performance pass, in-game testing.

## Open questions for the owner
- Economy plugin: Vault assumed, not confirmed.
- Key price 250,000 and winner reward `eco give {player} 10000000` are placeholders in config.yml.
- Known limit: snapshots don't keep chest contents or sign text.
