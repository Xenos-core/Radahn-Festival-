# Notes for whoever picks this up next (human or agent)

Read [HANDOFF.md](HANDOFF.md) first for where things stand. Then read [docs/SPEC.md](docs/SPEC.md),
which has the owner's requirements and every decision made so far, and [PLAN.md](PLAN.md) for the layers.

## The project
Radahn Festival is a 20-player last-one-standing tournament for a **Canvas (Folia fork) 26.1.2** server with 200+ players.
It's Java 25, package `dev.macronis.radahn`, and the author is **Macronis** everywhere (plugin.yml, README, PAPI expansion).

## Build
```
./gradlew build      # JDK 25, jar in build/libs/
```
Deps: folia-api 26.1.2.build.8-stable, VaultAPI 1.7.1, PlaceholderAPI 2.11.6 (all compileOnly), shadow 9.2.2.

## Rules that must not break
- **Folia threading.** Never touch an entity off its own scheduler, or a block off its region scheduler.
  Use `util/Tasks`: `entity*` for players and entities, `region*` for blocks, `global*` for the festival clock,
  `io` (virtual threads) for disk and database work. There's no main thread and no `Bukkit.getScheduler()`.
- Arenas are regions inside an existing world. They're restored from the gzip snapshot, and only changed blocks are restored.
- Spectators are **not** in spectator gamemode. They're in adventure mode inside the stands zone, with a spyglass and no PvP, and every command is locked except `/leave`.
- Rewards are console command lists in config. Vault is used only to buy keys.
- Admin commands go under `radahn.admin`. Player features go in the `/radahn` menu (`menu/FestivalMenu`), and its buttons just run commands.
- Every player-facing line lives in `messages.yml` as MiniMessage. Don't hardcode text.

## Style
- Write code the way a developer would: few comments, and only useful ones. No boilerplate banners.
- Keep commits small, lowercase and short ("fix chain angle"). Push to `main`.
- Commit author: `Xenos-core <162848542+Xenos-core@users.noreply.github.com>`.
- Work one step at a time, then give a short report. The owner doesn't want half-finished work left lying around.

## Testing
Nothing has been verified on a live server yet. Use `/radahn test <effect|all>` to see the effects, then run a 2-player festival.
Watch closely: the blade ItemDisplay (size, tip-down rotation), the Mannequin copies, the chain transforms, shards on the floor, the boss bar, and the player heads in chat.
Cinematics go through `festival/cinematic/stage/`: spawn with `Stage.spawn`, move displays with `Displays.pose`, never teleport a display.
Colours come from the palette in messages.yml (`plugin.messages().palette()`), never hardcode one.
