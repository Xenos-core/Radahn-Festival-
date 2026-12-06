package dev.macronis.radahn.festival;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.festival.cinematic.BanRitual;
import dev.macronis.radahn.festival.cinematic.Chains;
import dev.macronis.radahn.festival.cinematic.Deaths;
import dev.macronis.radahn.festival.cinematic.Signing;
import dev.macronis.radahn.festival.cinematic.SkyPull;
import dev.macronis.radahn.festival.cinematic.Victory;
import dev.macronis.radahn.session.PlayerStash;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Runs one festival at a time, start to finish. The phase only ever changes on the
 * global region thread; anything that touches a player hops onto that player's thread.
 */
public final class FestivalService {

    public enum StartResult { OK, ALREADY_RUNNING, NO_ARENA, ARENA_BUSY, ARENA_UNPLAYABLE }
    public enum JoinResult { OK, NOT_OPEN, ALREADY_IN, FULL, NO_KEY, BANNED, LOADING }

    private static final Set<Integer> REMINDERS = Set.of(240, 180, 120, 60, 30, 10, 5, 3, 2, 1);
    private static final Title.Times SNAPPY = Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(200));

    private final RadahnFestival plugin;
    private final Sessions sessions;
    private final SkyPull pull;
    private final Signing signing;
    private final Chains chains;
    private final Deaths deaths;
    private final BanRitual ritual;
    private final Victory victory;
    private final AtomicReference<Festival> current = new AtomicReference<>();
    private ScheduledTask clock;
    private ScheduledTask signingTask;
    private volatile BossBar lootBar;
    private final Set<Player> lootViewers = ConcurrentHashMap.newKeySet();

    public FestivalService(RadahnFestival plugin, Sessions sessions) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.pull = new SkyPull(plugin);
        this.signing = new Signing(plugin);
        this.chains = new Chains(plugin);
        this.deaths = new Deaths(plugin);
        this.ritual = new BanRitual(plugin);
        this.victory = new Victory(plugin);
    }

    public Festival current() {
        return current.get();
    }

    public boolean queued(UUID uuid) {
        Festival f = current.get();
        return f != null && f.phase() == Phase.QUEUE && f.queue().contains(uuid);
    }

    // --- start / stop ------------------------------------------------------

    /** @param arenaName null to let rotation/random pick one */
    public StartResult start(String arenaName) {
        if (current.get() != null) return StartResult.ALREADY_RUNNING;

        int min = plugin.settings().festival().minPlayers();
        Arena arena;
        if (arenaName == null) {
            arena = plugin.arenas().pick(plugin.settings().festival().arenaPick(), min);
            if (arena == null) return StartResult.NO_ARENA;
        } else {
            arena = plugin.arenas().get(arenaName).orElse(null);
            if (arena == null) return StartResult.NO_ARENA;
            if (arena.status() != Arena.Status.READY) return StartResult.ARENA_BUSY;
            if (!arena.playable(min)) return StartResult.ARENA_UNPLAYABLE;
        }

        var festival = new Festival(arena, plugin.settings().festival().matchmakingSeconds());
        if (!current.compareAndSet(null, festival)) return StartResult.ALREADY_RUNNING;
        if (!arena.claim(Arena.Status.READY, Arena.Status.IN_USE)) {
            current.compareAndSet(festival, null);
            return StartResult.ARENA_BUSY;
        }
        arena.placed().clear();

        Bukkit.getServer().sendMessage(plugin.messages().get("announce",
                Placeholder.unparsed("arena", arena.name()),
                Placeholder.unparsed("reward", plugin.settings().rewards().label()),
                Placeholder.unparsed("time", clock(festival.secondsLeft()))));
        everyone(p -> {
            p.playSound(p, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 0.7f);
            p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 0.6f);
        });

        plugin.tasks().global(() -> clock = plugin.tasks().globalTimer(20, 20, t -> tick(festival)));
        return StartResult.OK;
    }

    /** Admin abort. Everyone goes home with what they have, the queue gets their keys back. */
    public boolean stop() {
        Festival f = current.get();
        if (f == null) return false;
        plugin.tasks().global(() -> {
            if (current.get() != f) return;
            // past the queue everyone in it already spent their key on the fight
            List<UUID> refunds = null;
            synchronized (f.queue()) {
                if (f.phase() == Phase.QUEUE) {
                    f.phase(Phase.ENDING);
                    refunds = List.copyOf(f.queue());
                }
            }
            if (refunds != null) refunds.forEach(plugin.keys()::refund);
            broadcast("festival.stopped");
            if (refunds != null) {
                f.arena().status(Arena.Status.READY);
                close(f);
            } else {
                wrapUp(f, null, false);
            }
        });
        return true;
    }

    // --- queue -------------------------------------------------------------

    /** Player thread. */
    public JoinResult join(Player player) {
        Festival f = current.get();
        if (f == null || f.phase() != Phase.QUEUE) return JoinResult.NOT_OPEN;

        var profile = plugin.profiles().get(player);
        if (profile == null) return JoinResult.LOADING;
        if (profile.banned()) return JoinResult.BANNED;
        if (sessions.in(player) || f.queue().contains(player.getUniqueId())) return JoinResult.ALREADY_IN;

        int max = Math.min(plugin.settings().festival().maxPlayers(), f.arena().spawns().size());
        synchronized (f.queue()) {
            if (f.phase() != Phase.QUEUE) return JoinResult.NOT_OPEN;
            if (f.queue().size() >= max) return JoinResult.FULL;
            if (!plugin.keys().spend(player)) return JoinResult.NO_KEY;
            f.queue().add(player.getUniqueId());
        }
        f.remember(player.getUniqueId(), player.getName());

        broadcast("festival.signed", Placeholder.unparsed("player", player.getName()),
                Placeholder.unparsed("count", String.valueOf(f.queue().size())),
                Placeholder.unparsed("max", String.valueOf(max)));
        player.playSound(player, Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.8f);
        return JoinResult.OK;
    }

    /** Leaving the queue before it closes, key comes back. */
    public boolean leaveQueue(UUID uuid) {
        Festival f = current.get();
        if (f == null) return false;
        synchronized (f.queue()) {
            if (f.phase() != Phase.QUEUE || !f.queue().remove(uuid)) return false;
        }
        plugin.keys().refund(uuid);
        return true;
    }

    // --- the clock ---------------------------------------------------------

    private void tick(Festival f) {
        if (current.get() != f) return;
        switch (f.phase()) {
            case QUEUE -> tickQueue(f);
            case COUNTDOWN -> tickCountdown(f);
            case FIGHTING -> {
                if (f.alive().size() <= 1) beginLooting(f);
                else fightBar(f);
            }
            case LOOTING -> tickLooting(f);
            default -> { }
        }
    }

    private void fightBar(Festival f) {
        List<UUID> ids;
        synchronized (f.alive()) {
            ids = List.copyOf(f.alive());
        }
        var alive = Placeholder.unparsed("alive", String.valueOf(ids.size()));
        // only the kill count differs, so parse once per count rather than once per fighter
        Map<Integer, Component> bars = new HashMap<>();
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            Component bar = bars.computeIfAbsent(f.kills(id), k -> plugin.messages().get("festival.action-alive",
                    alive, Placeholder.unparsed("kills", String.valueOf(k))));
            plugin.tasks().entity(p, () -> p.sendActionBar(bar));
        }
    }

    private void tickQueue(Festival f) {
        int max = Math.min(plugin.settings().festival().maxPlayers(), f.arena().spawns().size());
        int full = plugin.settings().festival().fullQueueSeconds();
        if (f.queue().size() >= max && f.secondsLeft() > full) {
            f.secondsLeft(full);
            broadcast("festival.full", Placeholder.unparsed("time", clock(full)));
        }

        int left = f.tickDown();
        if (left > 0) {
            if (REMINDERS.contains(left)) {
                broadcast("festival.reminder", Placeholder.unparsed("time", clock(left)),
                        Placeholder.unparsed("count", String.valueOf(f.queue().size())),
                        Placeholder.unparsed("max", String.valueOf(max)));
            }
            return;
        }

        // drop anyone who logged off while queued, they already got refunded on quit
        List<UUID> fighters = new ArrayList<>();
        synchronized (f.queue()) {
            for (UUID id : f.queue()) {
                if (Bukkit.getPlayer(id) != null) fighters.add(id);
            }
            // nobody joins or leaves the queue past this point
            f.phase(Phase.GATHERING);
        }
        if (fighters.size() < plugin.settings().festival().minPlayers()) {
            f.phase(Phase.ENDING);
            f.queue().forEach(plugin.keys()::refund);
            broadcast("festival.not-enough", Placeholder.unparsed("min", String.valueOf(plugin.settings().festival().minPlayers())));
            f.arena().status(Arena.Status.READY);
            close(f);
            return;
        }
        gather(f, fighters);
    }

    private void gather(Festival f, List<UUID> fighters) {
        f.arena().dirty(true);
        plugin.arenas().save();

        List<Spot> spawns = new ArrayList<>(f.arena().spawns());
        Collections.shuffle(spawns);

        List<String> names = new ArrayList<>();
        for (int i = 0; i < fighters.size(); i++) {
            Player p = Bukkit.getPlayer(fighters.get(i));
            Location spawn = i < spawns.size() ? spawns.get(i).toLocation() : null;
            if (p == null || spawn == null) {
                f.queue().remove(fighters.get(i));
                plugin.keys().refund(fighters.get(i));
                continue;
            }
            f.alive().add(p.getUniqueId());
            names.add(p.getName());
            UUID id = p.getUniqueId();
            plugin.tasks().entity(p, () -> enter(f, p, spawn), () -> eliminate(id, null, Cause.QUIT));
            // already gone and their quit didn't see them as alive yet
            if (!p.isConnected()) eliminate(id, null, Cause.QUIT);
        }

        broadcast("festival.gathering", Placeholder.unparsed("count", String.valueOf(names.size())));

        // the names get written while people are still in the air; never start counting
        // before the last one could have landed
        long started = System.currentTimeMillis();
        long minimum = (plugin.settings().cinematics().liftTicks() + 30) * 50L;
        signingTask = signing.play(names, () -> {
            synchronized (f.alive()) {
                return List.copyOf(f.alive());
            }
        }, () -> {
            long wait = Math.max(1, (minimum - (System.currentTimeMillis() - started)) / 50);
            plugin.tasks().globalLater(wait, () -> {
                if (current.get() != f || f.phase() != Phase.GATHERING) return;
                f.phase(Phase.COUNTDOWN);
                f.secondsLeft(plugin.settings().festival().countdownSeconds() + 1);
            });
        });
    }

    /** Puts one fighter into the arena. Their own thread. */
    private void enter(Festival f, Player p, Location spawn) {
        if (current.get() != f || !f.phase().inArena()) {
            // stopped before they got in
            skip(f, p.getUniqueId());
            return;
        }
        // fighters keep their own gear, we only promise to bring them back
        PlayerStash stash = PlayerStash.capture(p, false);
        Sessions.Entry entry = sessions.join(p, f.arena(), Role.FIGHTER, stash);
        if (entry == null) {
            // somehow already in something, give the key back and skip them
            skip(f, p.getUniqueId());
            return;
        }
        plugin.stashes().save(p.getUniqueId(), stash);
        var profile = plugin.profiles().get(p);
        if (profile != null) profile.addPlayed();

        p.closeInventory();
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false);
        p.setFlying(false);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);

        entry.releasing(true);
        entry.lift(pull.pull(p, spawn, plugin.settings().cinematics().liftTicks(), () -> sessions.get(p) == entry, () -> {
            entry.lift(null);
            entry.releasing(false);
            if (current.get() == f && f.isAlive(p.getUniqueId()) && !f.phase().equals(Phase.FIGHTING)) {
                chains.bind(p, plugin.settings().cinematics().chains());
            }
        }));
    }

    private void skip(Festival f, UUID id) {
        if (!f.alive().remove(id)) return;
        f.queue().remove(id);
        plugin.keys().refund(id);
    }

    private void tickCountdown(Festival f) {
        int left = f.tickDown();
        if (left > 0) {
            Component title = plugin.messages().get("festival.countdown-title", Placeholder.unparsed("seconds", String.valueOf(left)));
            Component sub = plugin.messages().get("festival.countdown-subtitle");
            float pitch = 0.6f + (10 - Math.min(10, left)) * 0.1f;
            fighters(f, p -> {
                p.showTitle(Title.title(title, sub, SNAPPY));
                p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, pitch);
                p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.7f, pitch);
            });
            return;
        }

        f.phase(Phase.FIGHTING);
        Component title = plugin.messages().get("festival.fight-title");
        Component sub = plugin.messages().get("festival.fight-subtitle");
        fighters(f, p -> {
            chains.blast(p);
            p.showTitle(Title.title(title, sub));
            p.playSound(p, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
            p.playSound(p, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.2f);
        });
        if (f.alive().size() <= 1) beginLooting(f);
    }

    // --- eliminations -----------------------------------------------------

    public enum Cause { KILLED, DIED, LEFT, QUIT, BANNED }

    public Deaths deaths() {
        return deaths;
    }

    public SkyPull pull() {
        return pull;
    }

    public Signing signing() {
        return signing;
    }

    public Chains chains() {
        return chains;
    }

    public BanRitual ritual() {
        return ritual;
    }

    public Victory victory() {
        return victory;
    }

    /**
     * Takes someone out of the fight. Safe from any thread; the win check happens
     * on the next clock tick.
     */
    public void eliminate(UUID victim, UUID killer, Cause cause) {
        Festival f = current.get();
        if (f == null || !f.alive().remove(victim)) return;
        f.fallen().add(victim);
        chains.release(victim, false);

        var vp = plugin.profiles().getOnline(victim);
        vp.ifPresent(p -> p.addDeath());
        if (killer != null && !killer.equals(victim)) {
            f.addKill(killer);
            plugin.profiles().getOnline(killer).ifPresent(p -> p.addKill());
        }

        String key = switch (cause) {
            case KILLED -> killer != null ? "festival.slain" : "festival.died";
            case DIED -> "festival.died";
            case LEFT -> "festival.forfeit";
            case QUIT -> "festival.fled";
            case BANNED -> "festival.banished";
        };
        broadcastArena(f, key,
                Placeholder.unparsed("player", f.name(victim)),
                Placeholder.unparsed("killer", killer == null ? "" : f.name(killer)),
                Placeholder.unparsed("left", String.valueOf(f.alive().size())));
    }

    /** /leave mid-fight: counts as a death, their gear stays behind. Player thread. */
    public void forfeit(Player p) {
        Festival f = current.get();
        Sessions.Entry entry = sessions.get(p);
        if (f == null || entry == null || entry.role() != Role.FIGHTER) return;

        deaths.rip(p);
        dropEverything(p);
        eliminate(p.getUniqueId(), null, Cause.LEFT);
        sendHome(p);
    }

    /**
     * Ban ritual for whoever's in the festival right now, then out they go.
     * Player thread. False if they weren't in it (the ban still stands).
     */
    public boolean banish(Player p) {
        UUID id = p.getUniqueId();
        if (leaveQueue(id)) return false;
        Sessions.Entry entry = sessions.get(p);
        if (entry == null || p.isDead()) return false;

        entry.releasing(true);
        entry.cancelLift();
        chains.release(id, false);
        ritual.play(p, () -> {
            if (entry.role() == Role.FIGHTER) {
                dropEverything(p);
                eliminate(id, null, Cause.BANNED);
                sendHome(p);
            } else {
                plugin.spectators().leave(p);
            }
        });
        return true;
    }

    /** Logged off mid-fight. Their stuff drops, the stash file brings them home next login. */
    public void quit(Player p) {
        UUID id = p.getUniqueId();
        chains.release(id, false);
        ritual.land(p);
        Festival f = current.get();
        if (f != null && f.phase() == Phase.QUEUE) {
            leaveQueue(id);
            return;
        }
        Sessions.Entry entry = sessions.get(p);
        boolean fighter = entry != null && entry.role() == Role.FIGHTER;
        if (fighter) {
            entry.cancelLift();
            sessions.remove(entry);
        }
        if (f == null) return;
        // the winner walking off mid-loot keeps their stuff, the clock notices they're gone and wraps up
        if (f.phase() == Phase.LOOTING) return;
        if (f.isAlive(id)) {
            if (fighter) {
                // the chains drag a copy of them under, the real one is already gone
                deaths.rip(p);
                dropEverything(p);
            }
            eliminate(id, null, Cause.QUIT);
        }
    }

    private void dropEverything(Player p) {
        Location at = p.getLocation();
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) at.getWorld().dropItemNaturally(at, item);
        }
        p.getInventory().clear();
        p.setLevel(0);
        p.setExp(0);
    }

    // --- the end -----------------------------------------------------------

    private UUID winner(Festival f) {
        synchronized (f.alive()) {
            return f.alive().isEmpty() ? null : f.alive().iterator().next();
        }
    }

    private void beginLooting(Festival f) {
        UUID winner = winner(f);
        int loot = plugin.settings().festival().lootSeconds();
        if (winner == null || loot <= 0 || Bukkit.getPlayer(winner) == null) {
            finish(f);
            return;
        }
        f.phase(Phase.LOOTING);
        f.secondsLeft(loot);
        lootBar = BossBar.bossBar(lootTitle(loot), 1f, BossBar.Color.BLUE, BossBar.Overlay.NOTCHED_10);
        BossBar bar = lootBar;
        arenaPlayers(f, p -> {
            lootViewers.add(p);
            plugin.tasks().entity(p, () -> p.showBossBar(bar));
        });
        Player champ = Bukkit.getPlayer(winner);
        if (champ != null) {
            Component title = plugin.messages().get("festival.victory-title");
            Component sub = plugin.messages().get("festival.victory-subtitle", Placeholder.unparsed("time", clock(loot)));
            plugin.tasks().entity(champ, () -> {
                champ.showTitle(Title.title(title, sub));
                victory.play(champ);
            });
        }
        broadcastArena(f, "festival.last-standing", Placeholder.unparsed("player", f.name(winner)),
                Placeholder.unparsed("time", clock(loot)));
    }

    private void tickLooting(Festival f) {
        UUID winner = winner(f);
        Player p = winner == null ? null : Bukkit.getPlayer(winner);
        int left = f.tickDown();
        if (p == null || left <= 0) {
            finish(f);
            return;
        }
        if (lootBar != null) {
            lootBar.name(lootTitle(left));
            lootBar.progress(Math.clamp(left / (float) plugin.settings().festival().lootSeconds(), 0f, 1f));
        }
    }

    private Component lootTitle(int left) {
        return plugin.messages().get("festival.loot-bar", Placeholder.unparsed("time", clock(left)));
    }

    private void hideLootBar() {
        BossBar bar = lootBar;
        if (bar == null) return;
        lootBar = null;
        for (Player p : List.copyOf(lootViewers)) plugin.tasks().entity(p, () -> p.hideBossBar(bar));
        lootViewers.clear();
    }

    private void finish(Festival f) {
        if (current.get() != f || f.phase() == Phase.ENDING) return;
        UUID winner = winner(f);
        List<UUID> podium = f.podium(winner);

        // rewards straight from config, place by place
        for (int i = 0; i < podium.size(); i++) {
            UUID id = podium.get(i);
            for (String cmd : plugin.settings().rewards().forPlace(i + 1)) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd
                        .replace("{player}", f.name(id))
                        .replace("{uuid}", id.toString()));
            }
        }
        if (winner != null) plugin.profiles().getOnline(winner).ifPresent(p -> p.addWin());
        Bukkit.getServer().sendMessage(results(f, winner, podium));
        wrapUp(f, winner, true);
    }

    /** Header, the top 3 with their heads, footer. One message so it doesn't get split by other chat. */
    private Component results(Festival f, UUID winner, List<UUID> podium) {
        var lines = new ArrayList<Component>();
        lines.add(plugin.messages().get("results.header"));
        lines.add(winner == null
                ? plugin.messages().get("results.no-winner")
                : plugin.messages().get("results.winner", Placeholder.unparsed("player", f.name(winner))));
        for (int i = 0; i < podium.size(); i++) {
            UUID id = podium.get(i);
            lines.add(plugin.messages().get("results.place-" + (i + 1),
                    Placeholder.component("head", Component.object(ObjectContents.playerHead(id))),
                    Placeholder.unparsed("player", f.name(id)),
                    Placeholder.unparsed("kills", String.valueOf(f.kills(id)))));
        }
        lines.add(plugin.messages().get("results.footer"));
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    /** Sends every fighter and spectator of this festival home, then cleans the arena. */
    private void wrapUp(Festival f, UUID winner, boolean natural) {
        f.phase(Phase.ENDING);
        for (Sessions.Entry entry : List.copyOf(sessions.all())) {
            if (entry.arena() != f.arena()) continue;
            Player p = Bukkit.getPlayer(entry.uuid());
            if (p == null) {
                sessions.remove(entry.uuid());
                continue;
            }
            plugin.tasks().entity(p, () -> {
                if (entry.role() == Role.SPECTATOR) plugin.spectators().leave(p);
                else sendHome(p);
            }, () -> sessions.remove(entry));
        }

        Arena arena = f.arena();
        close(f);
        // let everyone get out before blocks start changing under them
        plugin.tasks().globalLater(60, () -> plugin.regen().restore(arena, pct -> { })
                .thenAccept(r -> plugin.getLogger().info("Arena " + arena.name() + " reset after festival: " + r)));
    }

    /** Fighter going home with whatever they're holding. Player thread. */
    public void sendHome(Player p) {
        Sessions.Entry entry = sessions.remove(p.getUniqueId());
        if (entry == null) return;
        entry.cancelLift();
        if (entry.stash() == null) return;
        entry.releasing(true);
        if (p.isDead()) return; // respawn will route them, stash file stays for safety
        for (var rider : p.getPassengers()) {
            if (!plugin.stages().owns(rider)) continue;
            p.removePassenger(rider);
            plugin.stages().remove(rider);
        }
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        entry.stash().apply(p);
        p.teleportAsync(entry.stash().origin(), PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> {
            if (ok) plugin.stashes().discard(p.getUniqueId());
        });
    }

    private void close(Festival f) {
        hideLootBar();
        if (signingTask != null) {
            signingTask.cancel();
            signingTask = null;
        }
        chains.clear();
        for (Sessions.Entry entry : sessions.all()) {
            if (entry.arena() == f.arena()) entry.cancelLift();
        }
        if (clock != null) {
            clock.cancel();
            clock = null;
        }
        current.compareAndSet(f, null);
    }

    /** Server shutting down mid-festival: refund the queue, the rest is handled by stash files and dirty flags. */
    public void shutdown() {
        Festival f = current.get();
        if (f != null && f.phase() == Phase.QUEUE) f.queue().forEach(plugin.keys()::refund);
        current.set(null);
    }

    // --- helpers -----------------------------------------------------------

    private void fighters(Festival f, Consumer<Player> action) {
        List<UUID> ids;
        synchronized (f.alive()) {
            ids = List.copyOf(f.alive());
        }
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.tasks().entity(p, () -> action.accept(p));
        }
    }

    private void arenaPlayers(Festival f, Consumer<Player> action) {
        for (Sessions.Entry e : sessions.all()) {
            if (e.arena() != f.arena()) continue;
            Player p = Bukkit.getPlayer(e.uuid());
            if (p != null) action.accept(p);
        }
    }

    private void everyone(Consumer<Player> action) {
        for (Player p : Bukkit.getOnlinePlayers()) plugin.tasks().entity(p, () -> action.accept(p));
    }

    private void broadcast(String key, TagResolver... tags) {
        Bukkit.getServer().sendMessage(plugin.messages().get(key, tags));
    }

    /** Only the people in this festival (fighters and the stands) hear it. */
    private void broadcastArena(Festival f, String key, TagResolver... tags) {
        Component msg = plugin.messages().get(key, tags);
        for (Sessions.Entry e : sessions.all()) {
            if (e.arena() != f.arena()) continue;
            Player p = Bukkit.getPlayer(e.uuid());
            if (p != null) p.sendMessage(msg);
        }
    }

    static String clock(int seconds) {
        return seconds >= 60 ? String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60) : seconds + "s";
    }
}
