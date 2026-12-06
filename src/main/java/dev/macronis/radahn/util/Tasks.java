package dev.macronis.radahn.util;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Thin layer over Folia's schedulers so the rest of the code doesn't have to care
 * which one it needs. Rule of thumb:
 * <ul>
 *   <li>touching a player or entity - {@link #entity}</li>
 *   <li>touching blocks at a location - {@link #region}</li>
 *   <li>festival state / timers - {@link #global}</li>
 *   <li>disk or database - {@link #io}</li>
 * </ul>
 */
public final class Tasks {

    private final Plugin plugin;
    private final ExecutorService io = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("radahn-io-", 0).factory());

    public Tasks(Plugin plugin) {
        this.plugin = plugin;
    }

    // --- global region -----------------------------------------------------

    public void global(Runnable task) {
        plugin.getServer().getGlobalRegionScheduler().execute(plugin, task);
    }

    public ScheduledTask globalLater(long delayTicks, Runnable task) {
        return plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, t -> task.run(), Math.max(1, delayTicks));
    }

    public ScheduledTask globalTimer(long delayTicks, long periodTicks, Consumer<ScheduledTask> task) {
        return plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, task, Math.max(1, delayTicks), Math.max(1, periodTicks));
    }

    // --- regions -----------------------------------------------------------

    public void region(Location at, Runnable task) {
        plugin.getServer().getRegionScheduler().execute(plugin, at, task);
    }

    public ScheduledTask regionLater(Location at, long delayTicks, Runnable task) {
        return plugin.getServer().getRegionScheduler()
                .runDelayed(plugin, at, t -> task.run(), Math.max(1, delayTicks));
    }

    public ScheduledTask regionTimer(Location at, long delayTicks, long periodTicks, Consumer<ScheduledTask> task) {
        return plugin.getServer().getRegionScheduler()
                .runAtFixedRate(plugin, at, task, Math.max(1, delayTicks), Math.max(1, periodTicks));
    }

    public ScheduledTask chunkTimer(World world, int chunkX, int chunkZ, long periodTicks, Consumer<ScheduledTask> task) {
        return plugin.getServer().getRegionScheduler()
                .runAtFixedRate(plugin, world, chunkX, chunkZ, task, 1, Math.max(1, periodTicks));
    }

    // --- entities ----------------------------------------------------------
    // These silently do nothing if the entity is gone by the time they'd run,
    // which is exactly what we want for players who log out mid-animation.

    public void entity(Entity entity, Runnable task) {
        entity.getScheduler().run(plugin, t -> task.run(), null);
    }

    /** Like {@link #entity} but {@code retired} runs if the entity is gone before the task does. */
    public void entity(Entity entity, Runnable task, Runnable retired) {
        entity.getScheduler().run(plugin, t -> task.run(), retired);
    }

    public ScheduledTask entityTimer(Entity entity, long delayTicks, long periodTicks, Consumer<ScheduledTask> task, Runnable retired) {
        return entity.getScheduler().runAtFixedRate(plugin, task, retired, Math.max(1, delayTicks), Math.max(1, periodTicks));
    }

    public ScheduledTask entityLater(Entity entity, long delayTicks, Runnable task) {
        return entity.getScheduler().runDelayed(plugin, t -> task.run(), null, Math.max(1, delayTicks));
    }

    public ScheduledTask entityTimer(Entity entity, long delayTicks, long periodTicks, Consumer<ScheduledTask> task) {
        return entity.getScheduler().runAtFixedRate(plugin, task, null, Math.max(1, delayTicks), Math.max(1, periodTicks));
    }

    // --- io ----------------------------------------------------------------

    public CompletableFuture<Void> io(Runnable task) {
        return CompletableFuture.runAsync(task, io);
    }

    public <T> CompletableFuture<T> io(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, io);
    }

    /** Stops timers and waits for queued disk/database work to finish. */
    public void cancelAll() {
        plugin.getServer().getGlobalRegionScheduler().cancelTasks(plugin);
        plugin.getServer().getAsyncScheduler().cancelTasks(plugin);
        io.shutdown();
        try {
            if (!io.awaitTermination(5, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Some save tasks were still running on shutdown.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
