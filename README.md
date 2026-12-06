# Radahn Festival

A 20-player, last-one-standing tournament for **Folia / Canvas 26.1.2**. Made by **Macronis**.

An admin calls the festival, players spend a key to sign up, and the sky pulls them into the arena.
Bonds of light hold them through the countdown, a blast sets them loose, and only one walks out.
Everything is styled in one light blue to blue-purple palette, set once in `messages.yml`.
Everyone else watches from the stands.

## Features
- Folia-native: per-player, per-region and global schedulers, I/O on virtual threads
- Keys: first one free, buy more through Vault, admins can give, take or set them
- Simple arena setup with a clickable checklist after every step. Zone, NoLeaveZone and stands can each be a **box or a circle**
- Particle outlines for admins (boxes and circles), shown for a few seconds after every setup command
- NoLeaveZone that bounces players back and mirrors ender pearls off its walls, flat or round
- Outsiders are kept out of the pit while a festival runs, and only fighters can hurt fighters
- Sturdy blocks per arena (`/radahn arena block <name> add` with the block in hand, barriers always count): unbreakable during a festival and pearls bounce off them
- Stands zone for spectators: spyglass, no damage, every command locked except `/leave`
- Cinematics on smooth display-entity transforms: sky pull in a spiral of light, names written in one by one, glowing chains that grow out of the ground, a blast that throws them off
- Deaths: Radahn's greatsword falls as a meteor of light onto a copy of the body (Mannequin with their skin), with a shockwave, screen shake, astral shards and blue fire, and a floating name. Anyone who leaves or disconnects mid-fight is dragged under by chains of light
- Victory: the greatsword plants itself in front of the champion inside a column of light, with their name floating over them
- Killer takes the victim's armor. Winner gets a minute to loot (boss bar), then top 3 in chat with player heads
- Arena rebuilt from a snapshot after every festival, only changed blocks, budgeted per tick
- Crash-safe: inventories and return spots are stashed to disk
- Ban ritual (halo of shards, five judgments of light), stats, leaderboard, `/radahn` menu, PlaceholderAPI
- Every cinematic entity is tagged and never saved; leftovers from a crash are removed when their chunk loads

## Requirements
Canvas or Folia 26.1.2, Java 25. Optional: Vault plus an economy plugin, PlaceholderAPI.

## Setup
Every setup command prints the checklist again and shows the outlines for a few seconds.
Click a line of the checklist to put its command in chat.

1. Stand in the world of the arena: `/radahn arena create <name>`
2. The three areas, each a circle or a box:
   - circle, centred where you stand: `/radahn arena circle <name> <zone|noleave|stands> <radius> [minY maxY]`
   - box between two corners (`/radahn wand`, or `/radahn pos1` and `pos2`): `/radahn arena cuboid <name> <zone|noleave|stands>`

   Without heights a circle goes from 5 below your feet to 30 above (`arena-setup` in config.yml).
   The NoLeaveZone and the stands are clipped to the zone's height and have to fit inside it.
   The stands may wrap around the pit: the pit is cut out of them, so spectators can never step into the fight.
3. `/radahn arena addspawn <name>` on each entry point inside the NoLeaveZone (20), and `addstandspawn` a few times in the stands
4. With the arena clean: `/radahn arena snapshot <name>`
5. `/radahn arena status <name>` shows everything ticked, then `/radahn start`

A round colosseum, standing in its middle each time:
```
/radahn arena create colosseum
/radahn arena circle colosseum zone 45 60 110
/radahn arena circle colosseum noleave 24
/radahn arena circle colosseum stands 44
```

## Commands
| Command | Permission |
|---|---|
| `/radahn` (menu), `join`, `/leave` | `radahn.play` |
| `/radahn watch [arena]` | `radahn.watch` |
| `/radahn keys`, `buykey [amount]` | `radahn.keys` |
| `/radahn stats [player]`, `top` | `radahn.stats` |
| `/radahn start [arena]`, `stop`, `ban`, `unban`, `key`, `wand`, `pos1`, `pos2`, `admin`, `reload` | `radahn.admin` |
| `/radahn arena` `create`, `status`, `list`, `tp`, `delete`, `circle`, `cuboid`, `addspawn`, `removespawn`, `clearspawns`, `addstandspawn`, `removestandspawn`, `snapshot`, `reset` | `radahn.admin` |

## Testing effects
Admins can play every effect on themselves, no festival needed:
`/radahn test skypull|signing|chains|sword|rip|ban|victory|all`
`sword` drops the greatsword on a copy of you three blocks ahead. `rip` drags a copy of you under. `chains` binds you for 3 seconds, then the blast.
`ban` plays the ritual without banning. `victory` plays the champion cinematic with the loot boss bar. `all` runs them one after another.

## Placeholders
`%radahn_keys%` `%radahn_wins%` `%radahn_kills%` `%radahn_deaths%` `%radahn_played%`
`%radahn_phase%` `%radahn_arena%` `%radahn_players%` `%radahn_time%`

## Config
`config.yml` sets player counts, timers, key price, rewards (console commands, `{player}` / `{uuid}`), allowed commands and regen speed.
`messages.yml` holds every line in MiniMessage and the palette at the top. Tags: `<primary>` `<secondary>` `<accent>` `<soft>` `<text>` `<muted>` `<good>` `<bad>`,
gradients `<grad>` `<grad-r>` `<grad-wide>`, and `<sc>small caps</sc>`. Change the palette and the particles follow.
When a new style ships, your old file is kept as `messages-old.yml`.

## Contributing
See [AGENTS.md](AGENTS.md) and [HANDOFF.md](HANDOFF.md).

## Building
```
./gradlew build
```
Needs JDK 25. The jar ends up in `build/libs/`.
