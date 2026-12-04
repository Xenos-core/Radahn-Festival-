# Radahn Festival — Folia tournament plugin

## Core facts (from user, 2026-12-04)
- Name: Radahn Festival
- Type: tournament plugin
- Platform: Folia server (regionized multithreading — no Bukkit main-thread scheduler; use GlobalRegionScheduler / RegionScheduler / EntityScheduler / AsyncScheduler)
- Scale: 200+ concurrent players
- Language: Java 25
- Goals: highly optimised, feature-rich

## Requirements
(pending — user will send the full feature list next)

## Decisions log

## Requirements (2026-12-04, message 74496ac4)
- 20 players per festival; others can watch from a spectator stand; spectators can't drop items in arena.
- Admin marks 20 entry points; players spawn randomly on them.
- Last alive wins; killer gets victim's armor; winner gets 10,000,000 money.
- Admin starts; multi-line chat lore announcement; join costs a key; everyone gets 1 free key first time.
- Cinematics: smooth sky pull -> teleport with blindness -> animated "collecting the sworn" title -> chain lock (particles/items) -> countdown -> blast unleashes chains -> fight.
- Death: sword falls into victim + bleeding/hell effect, move to spectator stand.
- Winner gets 1 min to loot; end broadcast of top 3 with player heads.
- Arena must be regenerated each time (crystal PvP).
- Clean, polished; build layer by layer; plan .md first, code only after user says OK.
- Author everywhere: Macronis.

## Decisions log
- PLAN.md written and pushed to repo (commit "add festival plan"). Awaiting user's OK.
- Key price 250,000 is my placeholder default, not user-given.
- Arenas are regions in an existing world (Folia can't create worlds at runtime); restore from snapshot.

## Additions (message 0bc28709)
- /radahn opens a GUI menu with all player options; admin stuff stays commands.
- Admin: arena zone from corners; NoLeaveZone from corners (bounce back, no pearl out).
- Spectators NOT gamemode spectator: seated on admin-marked seats, only spyglass, peaceful (no damage/hunger/pvp), all commands locked except /leave.
- Ban ritual: lift, enchant-rune circle, 5 sonic booms, thrown out + festival-banned.
- Everyone returns to previous location; losers lose items.
- Matchmaking 5 minutes.
- Leave/disconnect = death; chains grab and rip body away (Mannequin for disconnect).
- Server: MC 26.1.2, Canvas (Folia fork). Rewards = configurable console commands (user will edit).
- User approved plan ("i think we complete this").

## Decisions log (cont.)
- Layer 0 done: gradle 9.9.3 wrapper, shadow 9.2.2, folia-api 26.1.2.build.8-stable, paper-plugin.yml api-version 26.1, package dev.macronis.radahn.
- Local toolchain: JDK at /workspace/tools/jdk-25.0.5.1+2 (aarch64). Build: JAVA_HOME=that ./gradlew build -q --no-daemon

## Additions (message b5b18273)
- Ender pearls bounce off NoLeaveZone walls.
- Admin mode particle outlines per arena: green arena zone, red NoLeaveZone, purple entry points + seats (my color choice).
- Layer 1 done: Database (Hikari; sqlite WAL / mariadb), radahn_players table, FestivalProfile (atomics), ProfileService (pre-login load, quit save, 5-min async autosave, flush on disable), KeyService (spend/refund/buy/admin edit online+offline), VaultHook (join-classpath), /radahn keys|buykey|key give/take/set|reload (Brigadier via LifecycleEvents), libraries via RadahnLoader (MavenLibraryResolver).
- Layer 2 done (80b3ddd): arenas, wand, admin outlines, seated spyglass spectators, crash-safe stash, /leave. Seat = non-persistent ItemDisplay 0.45 below spot; full stands double up seats; seats can't be in NoLeaveZone.
- Changed: no seats. Spectators get a stands zone (cuboid, gold outline) + spectator spawn points; they walk freely inside it and can't leave (move bounce, teleports blocked) until /leave.
- Layer 3 done: snapshot/reset, changed-blocks-only restore, parallel-chunks, debris sweep, dirty arenas reset on boot. Block entity contents (chest items, sign text) are not stored.
- Layer 4 done: full loop playable (plain teleport + title countdown; cinematics come in L5). NoLeaveZone bounce + mirrored pearls built here. Stop = everyone home with their gear + key refund. Quit mid-fight drops items, stash brings them home on rejoin. Winner quitting mid-loot keeps items. Permissions declared in paper-plugin.yml (were missing).
- Layer 5 done: SkyPull (levitation + portal/red dust trail, blindness, teleport), Signing (global title typewriter, 2 chars/tick over 10 names), Chains (4 iron_chain BlockDisplays per fighter spawned at feet, red shimmer, blast flings them via interpolation + explosion emitter). Config cinematics.lift-ticks/chains.
- Layer 6 done: armor to killer, sword death (ItemDisplay falls, blood, soul fire), Mannequin chain rip for /leave+quit, ban ritual + /radahn ban|unban. HANDOFF.md in repo.
- Layer 7 done: boss bar loot timer, VICTORY title, results block with ObjectContents.playerHead heads, /radahn stats [player], /radahn top (60s cache).
- Layer 8 done: FestivalMenu (buttons run commands), MenuListener, RadahnExpansion PAPI, README. All layers done; next is in-game testing.

## Restyle, animations, circle zones (2026-12-04)
- Owner: polish was too classic. Wants a modern look with a light blue to blue-purple gradient, animations in the quality of
  Xenos-core/KernelBanAnimation (inspired, not copied), arena setup like the practice core, and circle zones.
- Palette: primary #7DD3FC, secondary #6366F1, accent #A5B4FC, soft #E0E7FF, text #CBD5E1, muted #64748B, good #5EEAD4, bad #FB7185 (my picks around the owner's two ends).
- Radahn's identity: a greatsword falling as a meteor of light, astral shards (amethyst/echo/prismarine), soul (blue) fire.
- Setup: create, circle/cuboid per part, clickable checklist after every step. Stands may wrap around the pit (pit cut out).
- Default circle height 5 below / 30 above the admin's feet (my guess, configurable).
