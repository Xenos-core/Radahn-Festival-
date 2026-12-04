# Radahn Festival — Plan

> Author: **Macronis**
> Platform: Minecraft 26.1.2, Folia / Canvas, Java 25
> Format: 20-player free-for-all, last one standing wins

---

## 1. The flow of one festival

1. **Call** — an admin runs `/radahn start`. A multi-line announcement goes out in chat:
   the Festival of Radahn has begun, buy a key, join. It carries a clickable **[ JOIN ]** button.
2. **Queue** — players click join (or `/radahn join`). Joining costs **1 key**. Matchmaking runs
   for **5 minutes**. First 20 players get a slot; when 20 are in, the timer cuts short to 10s.
   If fewer than the minimum (default 2) join, the festival is cancelled and keys are refunded.
3. **The Pull** — each queued player is lifted into the sky smoothly (levitation + soft velocity, ~2s),
   then teleported into the arena with blindness, landing on one of the 20 marked entry points (random, no duplicates).
4. **The Signing** — an animated title: *"Collecting the sworn…"* with each player's name being
   "written in" letter by letter as they arrive.
5. **The Chains** — once everyone is in, every fighter is chained in place: chain links built from
   display entities circling and anchoring them to the ground, with a faint redstone-dust shimmer.
   They cannot move, jump, attack, or use items.
6. **Countdown** — 10 → 1 titles with rising sounds.
7. **The Blast** — a shockwave (explosion particles + sound, no block damage), the chains snap and fly
   outward, players are released. The fight begins.
8. **The Fight** — crystal PvP is allowed. When a player dies:
   - their **armor goes to the killer** (straight into inventory, overflow drops at the killer's feet),
   - a **death cinematic** plays at their body: a great sword falls from the sky into them,
     blood bursts out, and soul-fire flames rise ("bleeding in hell"),
   - they are moved to a **spectator seat**.
   - **Leaving counts as death** (`/leave` or disconnect): chains burst from the ground, grab the body
     and rip it down into the earth. For a disconnect the animation plays on a Mannequin wearing their skin.
9. **Last one standing** — the winner gets **1 minute** (boss bar countdown) to loot what they want.
10. **Results** — the festival ends, the winner's reward commands run (default 10,000,000 money),
    everyone goes back **exactly where they were before**. Winners keep their items; losers lose theirs, and chat shows the **top 3** with **player heads** next to their names.
11. **Regeneration** — the arena is rebuilt from its clean template so the next festival starts fresh.

---

## 2. Rules & protection

**Spectators** (anyone watching, plus eliminated fighters) — not spectator mode
- `/radahn watch` seats them on one of the seats the admin marked, overlooking the arena.
- Their inventory is stored safely and they get **only a spyglass**; it all comes back when they leave.
- Fully peaceful: no damage, no hunger drain, no PvP, no dropping/picking up/building.
- All commands locked except **`/leave`**, which sends them back where they were.

**Fighters**
- **NoLeaveZone**: an admin-set zone fighters can't leave. Walking, pearling or chorusing out of it
  bounces them back in. **Ender pearls bounce off the NoLeaveZone walls** like a mirror.
- Fight with their own gear; return to their old spot afterwards (losers without their items).
- Commands blocked during a match (whitelist in config).
- **Disconnect = eliminated** (chain rip-off animation). Their armor drops where they stood.
- No ender pearls/chorus outside the bounds, no elytra (configurable).

**Placement** — 1st is the winner, 2nd is the last one eliminated, 3rd the one before. Kills shown beside each.

---

## 3. Keys

- Virtual keys stored in the database (no item to dupe).
- Every player gets **1 free key** the first time they join the server.
- `/radahn buykey [amount]` — buys keys with money (price in config).
- Admins: `/radahn key give|take|set <player> <amount>`.
- Key is taken when you join the queue and refunded if the festival is cancelled.

---

## 4. Arena system

**Setup (admin)**
- `/radahn arena create <name>` → set the full arena zone from two corners (Radahn wand or `pos1`/`pos2`).
- `/radahn arena noleave <name>` → set the NoLeaveZone from two corners.
- `/radahn arena addspawn <name>` × 20 — marks entry points where you stand.
- `/radahn arena addseat <name>` — marks spectator seats (spectators sit on them).
- `/radahn arena snapshot <name>` — saves the clean template of the arena.
- `/radahn admin` — toggles **admin mode**: every arena is outlined in particles
  (green = arena zone, red = NoLeaveZone, purple = entry points & seats). Only you see them.

**Regeneration**
- Crystal fights wreck the terrain, so after every festival the arena is restored block-for-block from its template.
- The restore runs chunk by chunk on Folia's region threads with a per-tick budget, so no lag spike.
- Dropped items, crystals and leftover entities inside the arena are cleared.
- The arena is locked (`RESETTING`) until the restore finishes; `/radahn start` waits for it.
- Multiple arenas can be registered; the festival picks the next ready one (rotation or random, configurable).

> Folia can't create or unload worlds at runtime, so arenas live as regions inside an existing world
> (a dedicated arena world loaded at startup works best).

---

## 5. Menu, commands & permissions

**`/radahn` opens the Festival menu** — every player option in one GUI:
Join / Leave queue · Watch · My keys · Buy keys · My stats · Top players · How it works.
Admin commands stay as commands only.

**Ban ritual** — `/radahn ban <player> [reason]`: the player is lifted a little into the air,
enchanting-table runes circle around them, **5 sonic booms** fire into them, then they're thrown out of the
arena back to where they came from and can't join festivals until `/radahn unban`.


| Command | Permission |
|---|---|
| `/radahn join` / `leave` | `radahn.play` (default: everyone) |
| `/radahn watch` | `radahn.watch` (default: everyone) |
| `/radahn keys` / `buykey` | `radahn.keys` (default: everyone) |
| `/radahn stats [player]` / `top` | `radahn.stats` (default: everyone) |
| `/radahn start [arena]` / `stop` | `radahn.admin` |
| `/radahn arena …` | `radahn.admin` |
| `/radahn key …` | `radahn.admin` |
| `/radahn ban` / `unban <player>` | `radahn.admin` |
| `/leave` (inside the festival) | everyone |
| `/radahn reload` | `radahn.admin` |

---

## 6. Tech design (the "highly optimised" part)

- **Folia-native threading.** Nothing on the Bukkit main scheduler.
  - Per-player work (lift, chains, titles, freeze) → `EntityScheduler`
  - Arena blocks & particles → `RegionScheduler`
  - Festival state machine & timers → `GlobalRegionScheduler`
  - Database & file I/O → virtual threads (Java 25), never on a region thread
- **State machine:** `IDLE → ANNOUNCED → QUEUE → GATHERING → CHAINED → COUNTDOWN → FIGHT → LOOT → ENDING → RESETTING → IDLE`.
  One atomic state; every listener checks it first and bails fast.
- **Cheap listeners:** only arena participants are tracked (a `Set<UUID>`), so events from the other 180+
  players exit in one lookup.
- **Visuals with display entities** (ItemDisplay / BlockDisplay) with interpolation — smooth chains and
  falling sword animated client-side, no per-tick teleports. Particles are sent only to players nearby.
- **Arena snapshots** stored compressed (block palette + indices) and loaded off-thread.
- **Storage:** SQLite by default, MySQL/MariaDB optional (HikariCP). Player data cached while online,
  written back async.
- **Rewards are commands** in config (`{player}` placeholder), so any economy works.
  Default winner reward: `eco give {player} 10000000`. Buying keys uses Vault if present.
- **Messages:** all text in `messages.yml` with MiniMessage (colours, gradients, click buttons, `<head>` sprites for the top 3).
- **Optional:** PlaceholderAPI expansion (`%radahn_keys%`, `%radahn_wins%`, `%radahn_kills%`, …).

---

## 7. Build layers

Each layer is its own set of small commits and compiles on its own.

| # | Layer | What it delivers |
|---|---|---|
| 0 | **Skeleton** | Gradle (Kotlin DSL), Java 25 toolchain, `paper-plugin.yml` with `folia-supported`, main class, config & messages loading, scheduler helpers |
| 1 | **Data & keys** | Database, player profiles, keys, first free key, buy key, Vault hook |
| 2 | **Arena setup & protection** | Arena zone + NoLeaveZone from corners, admin-mode particle outlines, 20 spawns, seats, seated spyglass spectators, peaceful rules, `/leave`, return-to-origin |
| 3 | **Arena regeneration** | Snapshot, chunk-budgeted restore, entity cleanup, rotation, RESETTING lock |
| 4 | **Festival core** | State machine, admin start, announcement + join button, queue, refunds, stop |
| 5 | **Cinematics** | Sky pull, blindness, signing title animation, display-entity chains, countdown, blast release |
| 6 | **Combat & death** | Elimination, armor to killer, sword-and-blood cinematic, chain rip-off for leavers, NoLeaveZone bounce + pearl reflection, ban ritual |
| 7 | **Victory** | Loot minute boss bar, prize payout, top 3 with heads, stats |
| 8 | **Menu & polish** | Festival GUI, stats/top, PlaceholderAPI, reload, README, performance pass |

---

## 8. Defaults (all configurable)

| Setting | Default |
|---|---|
| Max players | 20 |
| Min players to start | 2 |
| Matchmaking time | 5 min |
| Countdown | 10s |
| Winner loot time | 60s |
| Winner reward | `eco give {player} 10000000` |
| Free keys on first join | 1 |
| Key price | 250,000 |
