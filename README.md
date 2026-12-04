# Radahn Festival

A 20-player, last-one-standing tournament for **Folia / Canvas 26.1.2**. Made by **Macronis**.

An admin calls the festival, players spend a key to sign up, and the red sky pulls them into the arena.
Chains hold them through the countdown, a blast sets them loose, and only one walks out.
Everyone else watches from the stands.

## Features
- Folia-native: per-player, per-region and global schedulers, I/O on virtual threads
- Keys: first one free, buy more through Vault, admins can give, take or set them
- Arena setup with a wand, plus coloured outlines for admins (zone, NoLeaveZone, stands, entry points)
- NoLeaveZone that bounces players back and mirrors ender pearls off its walls
- Stands zone for spectators: spyglass, no damage, every command locked except `/leave`
- Cinematics: sky pull, names written in one by one, display-entity chains, blast
- Deaths: a giant sword falls into the body. Anyone who leaves or disconnects mid-fight is dragged underground by chains (a Mannequin with their skin)
- Killer takes the victim's armor. Winner gets a minute to loot (boss bar), then top 3 in chat with player heads
- Arena rebuilt from a snapshot after every festival, only changed blocks, budgeted per tick
- Crash-safe: inventories and return spots are stashed to disk
- Ban ritual, stats, leaderboard, `/radahn` menu, PlaceholderAPI

## Requirements
Canvas or Folia 26.1.2, Java 25. Optional: Vault plus an economy plugin, PlaceholderAPI.

## Setup
1. `/radahn wand`, then select corners with left and right click
2. `/radahn arena create <name>` and `/radahn arena setzone <name>`
3. Select the pit, then `/radahn arena noleave <name>`
4. Select the stands, then `/radahn arena stands <name>`
5. `/radahn arena addspawn <name>` on 20 entry points, and `addstandspawn` a few times in the stands
6. With the arena clean: `/radahn arena snapshot <name>`
7. Check with `/radahn arena info <name>`, then `/radahn start`

## Commands
| Command | Permission |
|---|---|
| `/radahn` (menu), `join`, `/leave` | `radahn.play` |
| `/radahn watch [arena]` | `radahn.watch` |
| `/radahn keys`, `buykey [amount]` | `radahn.keys` |
| `/radahn stats [player]`, `top` | `radahn.stats` |
| `/radahn start [arena]`, `stop`, `ban`, `unban`, `key`, `arena ...`, `wand`, `admin`, `reload` | `radahn.admin` |

## Testing effects
Admins can play every effect on themselves, no festival needed:
`/radahn test skypull|signing|chains|sword|rip|ban|victory|all`
`sword` spawns a mannequin with your skin to drop the sword on. `ban` plays the ritual without banning. `all` runs them one after another.

## Placeholders
`%radahn_keys%` `%radahn_wins%` `%radahn_kills%` `%radahn_deaths%` `%radahn_played%`
`%radahn_phase%` `%radahn_arena%` `%radahn_players%` `%radahn_time%`

## Config
`config.yml` sets player counts, timers, key price, rewards (console commands, `{player}` / `{uuid}`), allowed commands and regen speed.
`messages.yml` holds every line in MiniMessage.

## Contributing
See [AGENTS.md](AGENTS.md) and [HANDOFF.md](HANDOFF.md).

## Building
```
./gradlew build
```
Needs JDK 25. The jar ends up in `build/libs/`.
