package dev.macronis.radahn.regen;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.arena.Zone;
import dev.macronis.radahn.festival.Phase;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * Snapshots arenas and puts them back after a festival.
 *
 * Folia rules apply: every chunk is read and written on the region thread that owns it,
 * a handful of chunks at a time, each with a per-tick block budget. Only blocks that
 * actually changed get written, so a lightly scratched arena resets in seconds.
 */
public final class RegenService {

    public enum Result { OK, BUSY, NO_ZONE, NO_SNAPSHOT, WORLD_MISSING, FAILED }

    private final RadahnFestival plugin;
    private final File dir;
    private final Map<String, SoftReference<Snapshot>> cache = new ConcurrentHashMap<>();
    private final Set<ScheduledTask> timers = ConcurrentHashMap.newKeySet();

    public RegenService(RadahnFestival plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "snapshots");
        dir.mkdirs();
    }

    public boolean hasSnapshot(Arena arena) {
        return file(arena).exists();
    }

    // --- capture -----------------------------------------------------------

    /**
     * Reads the arena zone as it is right now and saves it as the clean copy.
     * {@code progress} gets 0-100.
     */
    public CompletableFuture<Result> snapshot(Arena arena, IntConsumer progress) {
        if (arena.zone() == null) return CompletableFuture.completedFuture(Result.NO_ZONE);
        // circles are saved as their bounding box, the restore only writes inside the circle
        Cuboid box = arena.zone().bounds();
        World world = Bukkit.getWorld(box.world());
        if (world == null) return CompletableFuture.completedFuture(Result.WORLD_MISSING);
        if (!arena.claim(Arena.Status.READY, Arena.Status.RESETTING)) return CompletableFuture.completedFuture(Result.BUSY);

        Map<Long, Slice> slices = new ConcurrentHashMap<>();

        return pump(chunksOf(box), progress, (key, abort) -> {
            int cx = (int) (key >> 32), cz = (int) (long) key;
            var future = new CompletableFuture<Void>();
            if (abort.get()) {
                future.complete(null);
                return future;
            }
            Bukkit.getRegionScheduler().execute(plugin, world, cx, cz, () ->
                    world.getChunkAtAsync(cx, cz, true).thenAccept(chunk -> {
                        ChunkSnapshot snap = chunk.getChunkSnapshot(false, false, false);
                        // the snapshot is immutable, crunch it off the region thread
                        plugin.tasks().io(() -> slices.put(key, encode(snap, box, cx, cz)))
                                .whenComplete((v, err) -> finish(future, err));
                    }).exceptionally(err -> {
                        future.completeExceptionally(err);
                        return null;
                    }));
            return future;
        }).thenCompose(ok -> plugin.tasks().io(() -> {
            var ordered = new ArrayList<>(slices.values());
            ordered.sort(Comparator.comparingInt(Slice::chunkX).thenComparingInt(Slice::chunkZ));
            var snapshot = new Snapshot(box, ordered);
            try {
                snapshot.write(file(arena));
                cache.put(arena.name(), new SoftReference<>(snapshot));
                return Result.OK;
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Couldn't save snapshot for " + arena.name(), e);
                return Result.FAILED;
            }
        })).exceptionally(err -> {
            plugin.getLogger().log(Level.SEVERE, "Snapshot of " + arena.name() + " failed", err);
            return Result.FAILED;
        }).whenComplete((r, err) -> {
            arena.claim(Arena.Status.RESETTING, Arena.Status.READY);
            if (r == Result.OK) {
                arena.snapshotted(true);
                plugin.arenas().save();
            }
        });
    }

    private static Slice encode(ChunkSnapshot snap, Cuboid box, int cx, int cz) {
        int x0 = Math.max(box.minX(), cx << 4), x1 = Math.min(box.maxX(), (cx << 4) + 15);
        int z0 = Math.max(box.minZ(), cz << 4), z1 = Math.min(box.maxZ(), (cz << 4) + 15);

        Map<BlockData, Integer> lookup = new HashMap<>();
        List<String> palette = new ArrayList<>();
        var out = new ByteArrayOutputStream((x1 - x0 + 1) * (z1 - z0 + 1) * box.sizeY());

        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    BlockData data = snap.getBlockData(x & 15, y, z & 15);
                    Integer idx = lookup.get(data);
                    if (idx == null) {
                        idx = palette.size();
                        lookup.put(data, idx);
                        palette.add(data.getAsString());
                    }
                    Slice.writeVarInt(out, idx);
                }
            }
        }
        return new Slice(cx, cz, palette.toArray(String[]::new), out.toByteArray());
    }

    // --- restore -----------------------------------------------------------

    /**
     * Puts the arena back to its snapshot and clears fight debris. Takes a READY arena, or an
     * IN_USE one whose festival is over (wrap-up), never one that's still being fought in.
     */
    public CompletableFuture<Result> restore(Arena arena, IntConsumer progress) {
        if (arena.status() == Arena.Status.IN_USE && !festivalOver(arena)) return CompletableFuture.completedFuture(Result.BUSY);
        Arena.Status from = arena.status() == Arena.Status.IN_USE ? Arena.Status.IN_USE : Arena.Status.READY;
        return restore(arena, from, progress);
    }

    /** Restores only if the arena is still {@code from}, which moves to RESETTING atomically. */
    public CompletableFuture<Result> restore(Arena arena, Arena.Status from, IntConsumer progress) {
        if (from == Arena.Status.RESETTING) return CompletableFuture.completedFuture(Result.BUSY);
        if (!arena.snapshotted()) return CompletableFuture.completedFuture(Result.NO_SNAPSHOT);
        if (!arena.claim(from, Arena.Status.RESETTING)) return CompletableFuture.completedFuture(Result.BUSY);

        return load(arena).thenCompose(snapshot -> {
            World world = Bukkit.getWorld(snapshot.box().world());
            if (world == null) return CompletableFuture.completedFuture(Result.WORLD_MISSING);

            Map<Long, Slice> byKey = new HashMap<>();
            for (Slice s : snapshot.slices()) byKey.put(s.key(), s);
            int budget = Math.max(64, plugin.settings().blocksPerTick() / parallel());
            Zone zone = arena.zone();
            Zone mask = zone != null && zone.bounds().equals(snapshot.box()) ? zone : snapshot.box();

            return pump(new ArrayList<>(byKey.keySet()), progress,
                    (key, abort) -> restoreChunk(world, snapshot.box(), mask, byKey.get(key), budget, abort))
                    .thenApply(v -> Result.OK);
        }).exceptionally(err -> {
            plugin.getLogger().log(Level.SEVERE, "Restoring " + arena.name() + " failed", err);
            return Result.FAILED;
        }).whenComplete((r, err) -> {
            cache.remove(arena.name());
            arena.claim(Arena.Status.RESETTING, Arena.Status.READY);
            if (r == Result.OK && arena.dirty()) {
                arena.dirty(false);
                plugin.arenas().save();
            }
        });
    }

    private boolean festivalOver(Arena arena) {
        var festivals = plugin.festivals();
        var f = festivals == null ? null : festivals.current();
        return f == null || f.arena() != arena || f.phase() == Phase.ENDING;
    }

    private CompletableFuture<Void> restoreChunk(World world, Cuboid box, Zone mask, Slice slice, int budget, AtomicBoolean abort) {
        var future = new CompletableFuture<Void>();
        int cx = slice.chunkX(), cz = slice.chunkZ();

        Bukkit.getRegionScheduler().execute(plugin, world, cx, cz, () ->
                world.getChunkAtAsync(cx, cz, true).thenAccept(chunk -> {
                    if (abort.get()) {
                        future.complete(null);
                        return;
                    }
                    chunk.addPluginChunkTicket(plugin);
                    var job = new ChunkJob(world, box, mask, slice, budget);
                    ScheduledTask timer = plugin.tasks().chunkTimer(world, cx, cz, 1, task -> {
                        try {
                            if (abort.get()) {
                                end(task, chunk);
                                future.complete(null);
                                return;
                            }
                            if (!job.step()) return;
                            end(task, chunk);
                            sweep(chunk, mask);
                            future.complete(null);
                        } catch (RuntimeException e) {
                            end(task, chunk);
                            future.completeExceptionally(e);
                        }
                    });
                    if (timer != null) timers.add(timer);
                }).exceptionally(err -> {
                    future.completeExceptionally(err);
                    return null;
                }));
        return future;
    }

    private void end(ScheduledTask task, Chunk chunk) {
        task.cancel();
        timers.remove(task);
        chunk.removePluginChunkTicket(plugin);
    }

    /** Walks one slice, a budget's worth per tick. */
    private final class ChunkJob {
        private final World world;
        private final Zone mask;
        private final BlockData[] palette;
        private final Slice.Reader reader;
        private final int x0, z0, y0, nx, nz, total;
        private final int budget;
        private int i;

        ChunkJob(World world, Cuboid box, Zone mask, Slice slice, int budget) {
            this.world = world;
            this.mask = mask instanceof Cuboid ? null : mask;
            this.budget = budget;
            this.reader = new Slice.Reader(slice.data());
            this.palette = new BlockData[slice.palette().length];
            for (int p = 0; p < palette.length; p++) palette[p] = parse(slice.palette()[p]);

            int cx = slice.chunkX(), cz = slice.chunkZ();
            this.x0 = Math.max(box.minX(), cx << 4);
            this.z0 = Math.max(box.minZ(), cz << 4);
            this.y0 = box.minY();
            this.nx = Math.min(box.maxX(), (cx << 4) + 15) - x0 + 1;
            this.nz = Math.min(box.maxZ(), (cz << 4) + 15) - z0 + 1;
            this.total = nx * nz * box.sizeY();
        }

        /** @return true once the whole slice is done */
        boolean step() {
            int written = 0;
            // comparing is cheap, writing isn't - let reads run well ahead of the write budget
            int reads = budget * 8;
            while (i < total && written < budget && reads-- > 0) {
                BlockData want = palette[reader.next()];
                int x = x0 + i % nx;
                int z = z0 + (i / nx) % nz;
                int y = y0 + i / (nx * nz);
                i++;
                if (mask != null && !mask.containsBlock(x, y, z)) continue;
                if (!world.getBlockData(x, y, z).equals(want)) {
                    world.getBlockAt(x, y, z).setBlockData(want, false);
                    written++;
                }
            }
            return i >= total;
        }
    }

    private BlockData parse(String state) {
        try {
            return Bukkit.createBlockData(state);
        } catch (IllegalArgumentException e) {
            // block got renamed in an update or something - air beats a crash
            plugin.getLogger().warning("Unknown block state in snapshot, using air: " + state);
            return Material.AIR.createBlockData();
        }
    }

    /** Drops, crystals, arrows, tnt and the like. Anything the fight left lying around. */
    private static void sweep(Chunk chunk, Zone box) {
        for (Entity e : chunk.getEntities()) {
            if (!box.contains(e.getLocation())) continue;
            if (e instanceof Item || e instanceof ExperienceOrb || e instanceof EnderCrystal
                    || e instanceof Projectile || e instanceof TNTPrimed || e instanceof FallingBlock
                    || e instanceof AreaEffectCloud) {
                e.remove();
            }
        }
    }

    /** Arenas that were mid-fight when the server went down get cleaned on the next start. */
    public void restoreDirty() {
        for (Arena arena : plugin.arenas().all()) {
            if (!arena.dirty() || !arena.snapshotted()) continue;
            plugin.getLogger().info("Arena " + arena.name() + " wasn't reset last time, doing it now.");
            restore(arena, Arena.Status.READY, pct -> {}).thenAccept(r ->
                    plugin.getLogger().info("Arena " + arena.name() + " reset: " + r));
        }
    }

    // --- plumbing ----------------------------------------------------------

    /**
     * Feeds chunk jobs out a few at a time from the global tick, so a 400-chunk arena
     * doesn't load and lock 400 chunks at once.
     */
    private CompletableFuture<Void> pump(List<Long> keys, IntConsumer progress,
                                         BiFunction<Long, AtomicBoolean, CompletableFuture<Void>> job) {
        var done = new CompletableFuture<Void>();
        if (keys.isEmpty()) {
            done.complete(null);
            return done;
        }

        int max = parallel();
        var inFlight = new AtomicInteger();
        var finished = new AtomicInteger();
        var lastReported = new AtomicInteger(-1);
        // first chunk error stops the rest, done fails once every running job has let go
        var abort = new AtomicBoolean();
        var error = new AtomicReference<Throwable>();
        int[] next = {0};

        ScheduledTask pumpTask = plugin.tasks().globalTimer(1, 1, (ScheduledTask task) -> {
            if (done.isDone() || (abort.get() && inFlight.get() == 0)) {
                task.cancel();
                timers.remove(task);
                if (abort.get()) done.completeExceptionally(error.get());
                return;
            }
            while (!abort.get() && inFlight.get() < max && next[0] < keys.size()) {
                inFlight.incrementAndGet();
                job.apply(keys.get(next[0]++), abort).whenComplete((v, err) -> {
                    if (err != null && error.compareAndSet(null, err)) abort.set(true);
                    if (!abort.get()) {
                        int pct = finished.incrementAndGet() * 100 / keys.size();
                        // report every 10%, not every chunk
                        int bucket = pct / 10;
                        if (lastReported.getAndAccumulate(bucket, Math::max) < bucket) progress.accept(pct);
                        if (finished.get() == keys.size()) done.complete(null);
                    }
                    if (inFlight.decrementAndGet() == 0 && abort.get()) done.completeExceptionally(error.get());
                });
            }
        });
        if (pumpTask != null) timers.add(pumpTask);
        return done;
    }

    private CompletableFuture<Snapshot> load(Arena arena) {
        var ref = cache.get(arena.name());
        Snapshot cached = ref == null ? null : ref.get();
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return plugin.tasks().io(() -> {
            try {
                Snapshot s = Snapshot.read(file(arena));
                cache.put(arena.name(), new SoftReference<>(s));
                return s;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void forget(Arena arena) {
        cache.remove(arena.name());
        File f = file(arena);
        plugin.tasks().io(() -> {
            f.delete();
        });
    }

    /** Stops every running capture and restore. For onDisable. */
    public void shutdown() {
        for (ScheduledTask t : List.copyOf(timers)) t.cancel();
        timers.clear();
    }

    private int parallel() {
        return plugin.settings().regenParallelChunks();
    }

    private static List<Long> chunksOf(Cuboid box) {
        var keys = new ArrayList<Long>();
        for (int cx = box.minChunkX(); cx <= box.maxChunkX(); cx++) {
            for (int cz = box.minChunkZ(); cz <= box.maxChunkZ(); cz++) {
                keys.add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
            }
        }
        return keys;
    }

    private static void finish(CompletableFuture<Void> future, Throwable err) {
        if (err != null) future.completeExceptionally(err);
        else future.complete(null);
    }

    private File file(Arena arena) {
        return new File(dir, arena.name() + ".snap");
    }
}
