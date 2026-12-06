# Radahn Festival Handoff

## Repo
- `Xenos-core/Radahn-Festival-` (private), branch `main`
- 20-player last-one-standing tournament for Folia/Canvas 26.1.2, Java 25, package `dev.macronis.radahn`
- Jar: `build/libs/RadahnFestival-0.1.0.jar`
- Not yet tested on a live server

## House rules
See `AGENTS.md`. Folia threading only through `util/Tasks`, all player text in `messages.yml` as MiniMessage, few comments, small lowercase commits, push to `main`, nothing left half-done.

## Look
- Gradient light blue to blue-purple: `#7DD3FC → #A5B4FC → #6366F1`
- Palette tags in `messages.yml`: `<primary>`, `<secondary>`, `<muted>`, `<grad>`, `<grad-r>`, `<grad-wide>`, `<sc>`
- Old `messages.yml` is moved to `messages-old.yml` on load

## Arena setup
- `/radahn wand` gives a breeze rod: left click = corner 1, right click = corner 2. Or `/radahn pos1` / `pos2`
- While holding the wand the selection shows as white edges, corner 1 blue, corner 2 purple; stays a few seconds after (`arena-setup.flash-seconds`)
- `/radahn arena create <name>`
- `/radahn arena cuboid <name> zone|noleave|stands` uses the wand selection
- `/radahn arena circle <name> zone|noleave|stands <radius> [minY maxY]`, centred on you; default height feet-5 to feet+30 (`circle-below` / `circle-above`)
- `/radahn arena status <name>`
- `/radahn admin` toggles outlines for all arenas, circles get a ring at your own height
- Stands can wrap around the pit (the pit is cut out). Old `arenas.yml` still loads
- `/radahn arena block <name> add|remove|list` with a block in hand: sturdy blocks (saved as `sturdy-blocks`). During a festival they can't be broken, blown up or pushed, and pearls bounce off them. Barriers always count. Blocks placed during the festival never count, only the arena's own (`Arena.placed`, cleared on start)

## Guard (festival/GuardListener)
- While a festival is in the arena, players outside it (no session, no `radahn.admin`) are bounced off the NoLeaveZone, can't teleport or pearl in, and get sent to world spawn if they're already inside
- Only fighters can damage fighters. Before this, an outsider in the pit couldn't be hit by fighters but could hit them
- Pearls landing inside a sturdy block are cancelled

## Cinematics
Shared animation system: deaths (greatsword of light on a Mannequin copy), chain drag on leave/disconnect, pre-fight chains and blast, ban ritual, sky pull, victory.

## Open items
- Tune in game: greatsword size and angle, shard counts, label heights
- Wand only makes cuboids; circles come from the command
- Live server test of everything

## References
- Kernel-Practice-Core (private): arena setup UX reference
- KernelBanAnimation: inspiration only, don't copy code or visuals

## Review fixes (Dec 2026)
Whole-plugin review, every finding fixed. Main points:
- Shutdown order: festivals, stages, regen, outlines, autosave stop, io drain, arena save, profile flush, stashes, db.
- `/radahn stop` only refunds during the queue; join/leave/gather are locked against the phase change; `start` claims `current` and the arena atomically (`Arena.claim`).
- Fighter quit always cleans its session and `alive`, releases chains, cancels sky pull, gives gravity back.
- Regen claims status (IN_USE only when the festival on it is over), aborts cleanly on chunk errors, `regen.shutdown()` cancels timers.
- `/radahn watch` only works while a festival is live on that arena (`watch.not-live`).
- Arena setup edits require the arena to be READY. Admin commands run on the executor's own thread.
- Profiles: quit/rejoin safe, online edits applied in memory, `last_seen` column for name lookups (migrated automatically).
- Stash: corrupt files moved aside as `.bad`; fighters keep their current XP, spectators get theirs back.
Still not tested on a live server.
