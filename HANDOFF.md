# Radahn Festival - handoff

Author: Macronis. Folia/Canvas 26.1.2, Java 25. Package `dev.macronis.radahn`.
Build: `./gradlew build` (JDK 25) -> `build/libs/RadahnFestival-0.1.0.jar`.

## Where it stands
All layers (0-8) of PLAN.md are done and compile. **Nothing has been tested on a live server yet.**

Since then (owner asked for a modern look, better animations, practice-core style setup and circle zones):
- **Look:** one palette in `messages.yml` (`palette:`), light blue `#7DD3FC` to blue-purple `#6366F1`, accent `#A5B4FC`.
  Custom tags `<primary> <secondary> <accent> <soft> <text> <muted> <good> <bad>`, gradients `<grad> <grad-r> <grad-wide>`,
  `<sc>small caps</sc>` (`config/Palette`, `config/Messages`). Cinematic dust and glow colours read the same palette.
  messages.yml has `version: 2`; an older file is moved to `messages-old.yml` and replaced on load.
- **Menu:** 5 rows, light blue -> blue -> purple glass frame, gradient names, player head for stats, close button.
- **Cinematics** run on `festival/cinematic/stage/`: a `Stage` is one cinematic on one region thread with a tick `Timeline`.
  Every entity sits at the anchor and moves only through display transforms, so nothing leaves its region on Folia.
  Entities are tagged and non-persistent; `Stages` removes tagged leftovers when their chunk loads.
  Pieces: `Blade` (greatsword meteor of light), `ShardBurst` (astral shards with simple physics), `Impact` (flash,
  shockwave rings, camera shake per player on their own thread), `Replica` (Mannequin copy with skin and gear), `Label`.
  Inspired by KernelBanAnimation's structure, not copied: different weapon, shards instead of bones, Radahn palette.
- **Arena setup** like the practice core: `create`, then `circle`/`cuboid` for `zone|noleave|stands`, a clickable
  checklist after every step (`status`), outlines flash for `arena-setup.flash-seconds`, success/error sounds.
  Zones are `arena/Zone` (sealed): `Cuboid` or `Circle` (centre, radius, min/max Y). Circles snapshot their bounding box
  and the restore only writes blocks inside the circle. Pearls mirror off round walls along the radius.
  The stands may wrap around the pit; `Arena.inStands` cuts the pit out.

| Layer | State |
|---|---|
| 0 Skeleton | done |
| 1 Data & keys (SQLite/MariaDB, first free key, Vault buy) | done |
| 2 Arena setup, stands zone, spectators | done |
| 3 Regeneration (snapshot + budgeted restore) | done |
| 4 Festival core (start/queue/fight/loot/stop) | done |
| 5 Cinematics (sky pull, signing title, chains, blast) | done |
| 6 Combat & death (armor to killer, sword death, chain rip-off, ban ritual) | done |
| 7 Victory (loot boss bar, VICTORY title, results with player heads, /radahn stats, /radahn top) | done |
| 8 Menu (/radahn GUI), PlaceholderAPI, README | done |

## Admin setup, in order
1. `/radahn arena create <name>` in the arena's world.
2. Zone, pit and stands, each either:
   - `/radahn arena circle <name> <zone|noleave|stands> <radius> [minY maxY]` (centred on you; default height from
     `arena-setup.circle-below/above`, inner parts clipped to the zone's height), or
   - `/radahn wand` or `/radahn pos1` + `pos2`, then `/radahn arena cuboid <name> <zone|noleave|stands>`.
3. `/radahn arena addspawn <name>` on each entry point inside the pit (20), `addstandspawn` a few times in the stands.
4. With the arena clean: `/radahn arena snapshot <name>`.
5. `/radahn arena status <name>` must be all ticks. `/radahn admin` keeps the outlines on.
6. Players: `/radahn join`, `/radahn watch`, `/radahn stats [player]`, `/radahn top`, `/leave`.
7. `/radahn start [arena]`, `/radahn stop`, `/radahn ban <player> [reason]`, `/radahn unban <player>`.

## Code map
- `festival/FestivalService` - the whole loop on a 1s global clock: QUEUE -> GATHERING -> COUNTDOWN -> FIGHTING -> LOOTING -> ENDING.
- `festival/FighterListener` - NoLeaveZone bounce, mirrored pearls, freeze before the blast, command lock, death/respawn/quit, armor to killer.
- `festival/cinematic/` - SkyPull, Signing, Chains, Deaths (starfall + rip), BanRitual, Victory. Built on `stage/`.
- `arena/` - Arena, Zone (Cuboid | Circle), Spot. `arena/setup/` - wand, outlines (boxes and circles).
- `command/ArenaCommands` - setup commands and the checklist.
- `spectate/` - stands zone, spyglass, peace rules, cage until /leave.
- `regen/` - snapshots in `snapshots/<arena>.snap`, restore only changed blocks.
- `session/` - stash files in `stash/` bring people home after crashes or relogs.

## What's left
- In game, run `/radahn test all` first: every cinematic on yourself, a copy of you for the sword and the rip.
  Tune by eye: `Blade` size/landing height (`landed()`), the 135 degree tip-down rotation, shard count, label heights.
- Test on a real server: setup, a 2-player festival, crash mid-fight, regen speed.
- Fix whatever testing turns up (cinematic timings, chain angles, blade rotation).
- Try a circle arena end to end: walls bounce, pearls mirror off the curve, stands ring around the pit, regen.

## Open questions for the owner
- Economy plugin: Vault assumed, not confirmed.
- Key price 250,000 and winner reward `eco give {player} 10000000` are placeholders in config.yml.
- Known limit: snapshots don't keep chest contents or sign text.
- Default circle height (5 below, 30 above your feet) is my guess; change `arena-setup` if arenas are taller.
- Old `setzone`/`noleave`/`stands` commands were replaced by `cuboid <name> <part>`; arenas.yml from before still loads.
