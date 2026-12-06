package dev.macronis.radahn.arena.setup;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Circle;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.arena.Zone;
import dev.macronis.radahn.config.Palette;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws nearby arenas in particles, only for the admin looking. /radahn admin keeps it on,
 * setup commands show it for a few seconds by themselves. Boxes get their edges, circles
 * get a ring top and bottom plus a few posts.
 * <ul>
 *   <li>primary - arena zone</li>
 *   <li>secondary - NoLeaveZone</li>
 *   <li>good - spectator stands</li>
 *   <li>soft - entry points, accent - stand spawns</li>
 *   <li>white - your current wand selection, corner 1 primary, corner 2 secondary</li>
 * </ul>
 */
public final class AdminOutline implements Listener {

    private static final Particle.DustOptions SELECTION = new Particle.DustOptions(Color.WHITE, 1.0f);
    private static final double VIEW = 64;
    private static final double VIEW_SQ = VIEW * VIEW;
    private static final int MAX_POINTS = 900;
    private static final int POSTS = 8;

    private record View(ScheduledTask task, long until) {}

    /** One draw's worth of particles, shared by every shape in it. */
    private static final class Pen {
        final Player player;
        final Location eye;
        int left;

        Pen(Player player) {
            this.player = player;
            this.eye = player.getLocation();
            this.left = MAX_POINTS;
        }
    }

    private record Part(Zone zone, Particle.DustOptions dust) {}

    private final RadahnFestival plugin;
    private final Map<UUID, View> viewers = new ConcurrentHashMap<>();
    private final Map<UUID, ScheduledTask> selectionViews = new ConcurrentHashMap<>();
    private final Map<UUID, Long> selectionTouched = new ConcurrentHashMap<>();

    public AdminOutline(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    public boolean enabled(Player player) {
        View v = viewers.get(player.getUniqueId());
        return v != null && v.until == Long.MAX_VALUE;
    }

    /** Flips admin mode, returns the new state. */
    public boolean toggle(Player player) {
        boolean on = !enabled(player);
        stop(player.getUniqueId());
        if (on) start(player, Long.MAX_VALUE);
        return on;
    }

    /** Shows the outlines for a few seconds after a setup change, unless they're already on for good. */
    public void flash(Player player) {
        int seconds = plugin.settings().setup().flashSeconds();
        if (seconds <= 0 || enabled(player)) return;
        stop(player.getUniqueId());
        start(player, System.currentTimeMillis() + seconds * 1000L);
    }

    private void start(Player player, long until) {
        UUID id = player.getUniqueId();
        ScheduledTask task = plugin.tasks().entityTimer(player, 1, 10, t -> {
            if (System.currentTimeMillis() > until) {
                t.cancel();
                // only our own view, a newer one may have replaced it
                viewers.computeIfPresent(id, (k, v) -> v.task == t ? null : v);
                return;
            }
            draw(player);
        });
        if (task != null) viewers.put(id, new View(task, until));
    }

    private void stop(UUID id) {
        View v = viewers.remove(id);
        if (v != null) v.task.cancel();
    }

    private void draw(Player player) {
        Pen pen = new Pen(player);
        String world = pen.eye.getWorld().getName();
        Palette pal = plugin.messages().palette();

        drawSelection(pen);

        var parts = new ArrayList<Part>();
        for (Arena arena : plugin.arenas().all()) {
            if (!world.equals(arena.world())) continue;
            Zone zone = arena.zone();
            if (zone != null && !near(pen, zone)) continue;
            add(parts, pen, zone, pal.dust(pal.primary(), 1.3f));
            add(parts, pen, arena.noLeave(), pal.dust(pal.secondary(), 1.3f));
            add(parts, pen, arena.stands(), pal.dust(pal.good(), 1.2f));
            for (Spot s : arena.spawns()) pillar(pen, s, pal.dust(pal.soft(), 1.5f), 2.0);
            for (Spot s : arena.standSpawns()) pillar(pen, s, pal.dust(pal.accent(), 1.1f), 0.8);
        }

        double total = 0;
        for (Part part : parts) total += length(part.zone());
        double step = Math.max(0.5, total / Math.max(1, pen.left));
        for (Part part : parts) shape(pen, part.zone(), part.dust(), step);
    }

    private static boolean near(Pen pen, Zone zone) {
        return zone.distanceSquared(pen.eye.getX(), pen.eye.getY(), pen.eye.getZ()) <= VIEW_SQ;
    }

    private static void add(List<Part> parts, Pen pen, Zone zone, Particle.DustOptions dust) {
        if (zone != null && zone.world().equals(pen.player.getWorld().getName()) && near(pen, zone)) {
            parts.add(new Part(zone, dust));
        }
    }

    private static double length(Zone zone) {
        return switch (zone) {
            case Cuboid c -> 4.0 * ((c.maxX() + 1 - c.minX()) + (c.maxY() + 1 - c.minY()) + (c.maxZ() + 1 - c.minZ()));
            case Circle c -> c.circumference() * 3 + (c.maxY() + 1 - c.minY()) * POSTS;
        };
    }

    /**
     * Keeps the wand selection visible, like a WorldEdit CUI: while the wand is in hand,
     * and for a few seconds after the last corner change.
     */
    public void selection(Player player) {
        UUID id = player.getUniqueId();
        selectionTouched.put(id, System.currentTimeMillis());
        if (selectionViews.containsKey(id)) return;
        ScheduledTask task = plugin.tasks().entityTimer(player, 1, 4, t -> {
            long linger = Math.max(3, plugin.settings().setup().flashSeconds()) * 1000L;
            boolean holding = holdsWand(player);
            if (!player.isOnline() || (!holding && System.currentTimeMillis() - selectionTouched.getOrDefault(id, 0L) > linger)) {
                t.cancel();
                selectionViews.remove(id, t);
                return;
            }
            if (!enabled(player)) drawSelection(new Pen(player));
        });
        if (task != null) selectionViews.put(id, task);
    }

    private boolean holdsWand(Player player) {
        var inv = player.getInventory();
        return plugin.setup().isWand(inv.getItemInMainHand()) || plugin.setup().isWand(inv.getItemInOffHand());
    }

    private void drawSelection(Pen pen) {
        Player player = pen.player;
        var sel = plugin.setup().selection(player);
        String world = player.getWorld().getName();
        Palette pal = plugin.messages().palette();
        Location a = sel.first(), b = sel.second();
        if (a != null && a.getWorld().getName().equals(world)) marker(pen, a, pal.dust(pal.primary(), 1.0f));
        if (b != null && b.getWorld().getName().equals(world)) marker(pen, b, pal.dust(pal.secondary(), 1.0f));
        if (sel.complete() && a.getWorld().getName().equals(world)) {
            Cuboid box = Cuboid.of(a, b);
            box(pen, box, SELECTION, Math.max(0.5, length(box) / Math.max(1, pen.left)));
        }
    }

    private void marker(Pen pen, Location at, Particle.DustOptions dust) {
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        box(pen, new Cuboid(at.getWorld().getName(), x, y, z, x, y, z), dust, 0.25);
    }

    private void shape(Pen pen, Zone zone, Particle.DustOptions dust, double step) {
        switch (zone) {
            case Cuboid c -> box(pen, c, dust, step);
            case Circle c -> circle(pen, c, dust, step);
        }
    }

    private void circle(Pen pen, Circle c, Particle.DustOptions dust, double step) {
        double y1 = c.minY(), y2 = c.maxY() + 1;
        double ring = c.circumference();
        int points = Math.max(16, (int) (ring / step));
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            double x = c.x() + Math.cos(a) * c.radius(), z = c.z() + Math.sin(a) * c.radius();
            point(pen, x, y1, z, dust);
            point(pen, x, y2, z, dust);
        }
        // a ring at your own height so the edge is visible from inside
        double yFeet = Math.floor(pen.eye.getY()) + 0.1;
        if (yFeet > y1 + 1 && yFeet < y2 - 1) {
            for (int i = 0; i < points; i++) {
                double a = Math.PI * 2 * i / points;
                point(pen, c.x() + Math.cos(a) * c.radius(), yFeet, c.z() + Math.sin(a) * c.radius(), dust);
            }
        }
        for (int p = 0; p < POSTS; p++) {
            double a = Math.PI * 2 * p / POSTS;
            line(pen, c.x() + Math.cos(a) * c.radius(), y1, c.z() + Math.sin(a) * c.radius(), 0, 1, 0, y2 - y1, step, dust);
        }
        point(pen, c.x(), y1 + 0.2, c.z(), dust);
    }

    private void box(Pen pen, Cuboid c, Particle.DustOptions dust, double step) {
        double x1 = c.minX(), y1 = c.minY(), z1 = c.minZ();
        double x2 = c.maxX() + 1, y2 = c.maxY() + 1, z2 = c.maxZ() + 1;
        double[][] corners = {{x1, z1}, {x2, z1}, {x1, z2}, {x2, z2}};

        for (double[] cz : corners) line(pen, cz[0], y1, cz[1], 0, 1, 0, y2 - y1, step, dust);
        for (double y : new double[]{y1, y2}) {
            line(pen, x1, y, z1, 1, 0, 0, x2 - x1, step, dust);
            line(pen, x1, y, z2, 1, 0, 0, x2 - x1, step, dust);
            line(pen, x1, y, z1, 0, 0, 1, z2 - z1, step, dust);
            line(pen, x2, y, z1, 0, 0, 1, z2 - z1, step, dust);
        }
    }

    private void line(Pen pen, double x, double y, double z,
                      int dx, int dy, int dz, double length, double step, Particle.DustOptions dust) {
        for (double d = 0; d <= length && pen.left > 0; d += step) point(pen, x + dx * d, y + dy * d, z + dz * d, dust);
    }

    private void point(Pen pen, double x, double y, double z, Particle.DustOptions dust) {
        if (pen.left <= 0) return;
        double ex = x - pen.eye.getX(), ey = y - pen.eye.getY(), ez = z - pen.eye.getZ();
        if (ex * ex + ey * ey + ez * ez > VIEW_SQ) return;
        pen.left--;
        pen.player.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, dust);
    }

    private void pillar(Pen pen, Spot s, Particle.DustOptions dust, double height) {
        if (!s.world().equals(pen.player.getWorld().getName()) || s.distanceSquared(pen.eye) > VIEW_SQ) return;
        for (double h = 0; h <= height; h += 0.4) point(pen, s.x(), s.y() + h, s.z(), dust);
    }

    /** Stops every outline and selection view. For onDisable. */
    public void shutdown() {
        viewers.values().forEach(v -> v.task.cancel());
        viewers.clear();
        selectionViews.values().forEach(ScheduledTask::cancel);
        selectionViews.clear();
        selectionTouched.clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getNewSlot());
        if (!plugin.setup().isWand(item) || !player.hasPermission("radahn.admin")) return;
        var sel = plugin.setup().selection(player);
        if (sel.first() != null || sel.second() != null) selection(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        stop(id);
        ScheduledTask t = selectionViews.remove(id);
        if (t != null) t.cancel();
        selectionTouched.remove(id);
    }
}
