package dev.macronis.radahn.festival.cinematic.stage;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.config.Palette;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * One cinematic at one spot. Everything it does runs on the region thread that owns the anchor,
 * one tick at a time, and everything it spawns stays at the anchor (motion is done with display
 * transforms), so on Folia nothing ever leaves the region it was made in.
 */
public final class Stage {

    private final RadahnFestival plugin;
    private final Stages owner;
    private final Location anchor;
    private final World world;
    private final int limit;
    private final Timeline timeline = new Timeline();
    private final List<Entity> spawned = new ArrayList<>();
    private final AtomicBoolean done = new AtomicBoolean();
    private ScheduledTask timer;
    private ScheduledTask guard;

    Stage(RadahnFestival plugin, Stages owner, Location anchor, int limit) {
        this.plugin = plugin;
        this.owner = owner;
        this.anchor = anchor.clone();
        this.world = anchor.getWorld();
        this.limit = limit;
    }

    public Stage at(int tick, Runnable action) {
        timeline.at(tick, action);
        return this;
    }

    /** Relative to now, for cues added while it's running. */
    public Stage after(int ticks, Runnable action) {
        timeline.at(timeline.now() + Math.max(1, ticks), action);
        return this;
    }

    public Stage every(Ticker ticker) {
        timeline.add(ticker);
        return this;
    }

    public Stage start() {
        owner.started(this);
        timer = plugin.tasks().regionTimer(anchor, 1, 1, t -> tick());
        // if the region stops ticking us (chunk gone), still let go of the slot
        guard = plugin.tasks().globalLater(limit + 40L, () -> plugin.tasks().region(anchor, this::end));
        return this;
    }

    private void tick() {
        if (done.get()) {
            timer.cancel();
            return;
        }
        try {
            if (!world.isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4) || timeline.now() >= limit) {
                end();
                return;
            }
            timeline.step();
            if (timeline.idle()) end();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "A cinematic stopped early", t);
            end();
        }
    }

    /** Spawns at the anchor, tagged and non-persistent. Region thread only. */
    public <T extends Entity> T spawn(Class<T> type, Consumer<? super T> setup) {
        return spawn(anchor, type, setup);
    }

    public <T extends Entity> T spawn(Location at, Class<T> type, Consumer<? super T> setup) {
        T e = world.spawn(at, type, x -> {
            owner.own(x);
            if (setup != null) setup.accept(x);
        });
        spawned.add(e);
        return e;
    }

    /** Drops one entity early. */
    public void despawn(Entity e) {
        if (spawned.remove(e)) owner.remove(e);
    }

    public void end() {
        if (!done.compareAndSet(false, true)) return;
        if (timer != null) timer.cancel();
        if (guard != null) guard.cancel();
        timeline.clear();
        for (Entity e : spawned) owner.remove(e);
        spawned.clear();
        owner.ended(this);
    }

    void shutdown() {
        if (done.get()) return;
        // on disable we may not own the region; they're non-persistent, so the chunk drops them anyway
        if (plugin.getServer().isOwnedByCurrentRegion(anchor)) {
            end();
            return;
        }
        done.set(true);
        for (Entity e : spawned) owner.release(e);
        spawned.clear();
        owner.ended(this);
    }

    public boolean ended() {
        return done.get();
    }

    public Location anchor() {
        return anchor.clone();
    }

    public World world() {
        return world;
    }

    public int now() {
        return timeline.now();
    }

    public RadahnFestival plugin() {
        return plugin;
    }

    public Palette palette() {
        return plugin.messages().palette();
    }

    public ThreadLocalRandom random() {
        return ThreadLocalRandom.current();
    }
}
