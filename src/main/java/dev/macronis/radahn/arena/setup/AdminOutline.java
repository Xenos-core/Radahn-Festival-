package dev.macronis.radahn.arena.setup;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.arena.Spot;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Admin mode: draws every nearby arena in particles, only for the admin who turned it on.
 * <ul>
 *   <li>green - arena zone</li>
 *   <li>red - NoLeaveZone</li>
 *   <li>gold - spectator stands</li>
 *   <li>purple - entry points, lighter purple - spectator spawns</li>
 *   <li>white - your current wand selection</li>
 * </ul>
 */
public final class AdminOutline implements Listener {

    private static final Particle.DustOptions ZONE = new Particle.DustOptions(Color.fromRGB(0x3CFF5A), 1.3f);
    private static final Particle.DustOptions NO_LEAVE = new Particle.DustOptions(Color.fromRGB(0xFF2A2A), 1.3f);
    private static final Particle.DustOptions SPAWN = new Particle.DustOptions(Color.fromRGB(0x9B30FF), 1.5f);
    private static final Particle.DustOptions STANDS = new Particle.DustOptions(Color.fromRGB(0xFFC21A), 1.2f);
    private static final Particle.DustOptions STAND_SPAWN = new Particle.DustOptions(Color.fromRGB(0xD9A6FF), 1.1f);
    private static final Particle.DustOptions SELECTION = new Particle.DustOptions(Color.WHITE, 1.0f);

    // only bother with stuff this close, the client won't render further anyway
    private static final double VIEW = 64;
    private static final double VIEW_SQ = VIEW * VIEW;
    private static final int MAX_POINTS_PER_BOX = 900;

    private final RadahnFestival plugin;
    private final Map<UUID, ScheduledTask> viewers = new ConcurrentHashMap<>();

    public AdminOutline(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    public boolean enabled(Player player) {
        return viewers.containsKey(player.getUniqueId());
    }

    /** Flips admin mode, returns the new state. */
    public boolean toggle(Player player) {
        ScheduledTask running = viewers.remove(player.getUniqueId());
        if (running != null) {
            running.cancel();
            return false;
        }
        viewers.put(player.getUniqueId(), plugin.tasks().entityTimer(player, 1, 10, t -> draw(player)));
        return true;
    }

    private void draw(Player player) {
        Location eye = player.getLocation();
        String world = eye.getWorld().getName();
        double px = eye.getX(), py = eye.getY(), pz = eye.getZ();

        for (Arena arena : plugin.arenas().all()) {
            Cuboid zone = arena.zone();
            if (zone == null || !zone.world().equals(world)) continue;
            if (zone.distanceSquared(px, py, pz) > VIEW_SQ) continue;

            box(player, zone, ZONE);
            if (arena.noLeave() != null) box(player, arena.noLeave(), NO_LEAVE);
            if (arena.stands() != null) box(player, arena.stands(), STANDS);
            for (Spot s : arena.spawns()) pillar(player, s, SPAWN, 2.0);
            for (Spot s : arena.standSpawns()) pillar(player, s, STAND_SPAWN, 0.8);
        }

        var sel = plugin.setup().selection(player);
        if (sel.complete() && sel.first().getWorld().getName().equals(world)) {
            box(player, Cuboid.of(sel.first(), sel.second()), SELECTION);
        }
    }

    private void box(Player player, Cuboid c, Particle.DustOptions dust) {
        double x1 = c.minX(), y1 = c.minY(), z1 = c.minZ();
        double x2 = c.maxX() + 1, y2 = c.maxY() + 1, z2 = c.maxZ() + 1;

        // spread a fixed budget of points over all 12 edges so huge arenas don't flood the client
        double edges = 4 * ((x2 - x1) + (y2 - y1) + (z2 - z1));
        double step = Math.max(0.5, edges / MAX_POINTS_PER_BOX);

        Location eye = player.getLocation();
        double[][] corners = {{x1, z1}, {x2, z1}, {x1, z2}, {x2, z2}};

        for (double[] cz : corners) line(player, eye, cz[0], y1, cz[1], 0, 1, 0, y2 - y1, step, dust);
        for (double y : new double[]{y1, y2}) {
            line(player, eye, x1, y, z1, 1, 0, 0, x2 - x1, step, dust);
            line(player, eye, x1, y, z2, 1, 0, 0, x2 - x1, step, dust);
            line(player, eye, x1, y, z1, 0, 0, 1, z2 - z1, step, dust);
            line(player, eye, x2, y, z1, 0, 0, 1, z2 - z1, step, dust);
        }
    }

    private void line(Player player, Location eye, double x, double y, double z,
                      int dx, int dy, int dz, double length, double step, Particle.DustOptions dust) {
        for (double d = 0; d <= length; d += step) {
            double px = x + dx * d, py = y + dy * d, pz = z + dz * d;
            double ex = px - eye.getX(), ey = py - eye.getY(), ez = pz - eye.getZ();
            if (ex * ex + ey * ey + ez * ez > VIEW_SQ) continue;
            player.spawnParticle(Particle.DUST, px, py, pz, 1, 0, 0, 0, 0, dust);
        }
    }

    private void pillar(Player player, Spot s, Particle.DustOptions dust, double height) {
        if (s.distanceSquared(player.getLocation()) > VIEW_SQ) return;
        for (double h = 0; h <= height; h += 0.4) {
            player.spawnParticle(Particle.DUST, s.x(), s.y() + h, s.z(), 1, 0, 0, 0, 0, dust);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        ScheduledTask task = viewers.remove(event.getPlayer().getUniqueId());
        if (task != null) task.cancel();
    }
}
