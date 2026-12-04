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
                viewers.remove(id);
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
        Location eye = player.getLocation();
        String world = eye.getWorld().getName();
        Palette pal = plugin.messages().palette();

        for (Arena arena : plugin.arenas().all()) {
            if (!world.equals(arena.world())) continue;
            Zone zone = arena.zone();
            if (zone != null) {
                if (zone.distanceSquared(eye.getX(), eye.getY(), eye.getZ()) > VIEW_SQ) continue;
                shape(player, zone, pal.dust(pal.primary(), 1.3f));
            }
            if (arena.noLeave() != null) shape(player, arena.noLeave(), pal.dust(pal.secondary(), 1.3f));
            if (arena.stands() != null) shape(player, arena.stands(), pal.dust(pal.good(), 1.2f));
            for (Spot s : arena.spawns()) pillar(player, s, pal.dust(pal.soft(), 1.5f), 2.0);
            for (Spot s : arena.standSpawns()) pillar(player, s, pal.dust(pal.accent(), 1.1f), 0.8);
        }

        drawSelection(player);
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
                selectionViews.remove(id);
                return;
            }
            if (!enabled(player)) drawSelection(player);
        });
        if (task != null) selectionViews.put(id, task);
    }

    private boolean holdsWand(Player player) {
        var inv = player.getInventory();
        return plugin.setup().isWand(inv.getItemInMainHand()) || plugin.setup().isWand(inv.getItemInOffHand());
    }

    private void drawSelection(Player player) {
        var sel = plugin.setup().selection(player);
        String world = player.getWorld().getName();
        Palette pal = plugin.messages().palette();
        Location a = sel.first(), b = sel.second();
        if (sel.complete() && a.getWorld().getName().equals(world)) {
            box(player, Cuboid.of(a, b), SELECTION);
        }
        if (a != null && a.getWorld().getName().equals(world)) marker(player, a, pal.dust(pal.primary(), 1.0f));
        if (b != null && b.getWorld().getName().equals(world)) marker(player, b, pal.dust(pal.secondary(), 1.0f));
    }

    private void marker(Player player, Location at, Particle.DustOptions dust) {
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        box(player, new Cuboid(at.getWorld().getName(), x, y, z, x, y, z), dust, 0.25);
    }

    private void shape(Player player, Zone zone, Particle.DustOptions dust) {
        if (!zone.world().equals(player.getWorld().getName())) return;
        switch (zone) {
            case Cuboid c -> box(player, c, dust);
            case Circle c -> circle(player, c, dust);
        }
    }

    private void circle(Player player, Circle c, Particle.DustOptions dust) {
        Location eye = player.getLocation();
        double y1 = c.minY(), y2 = c.maxY() + 1;
        double ring = c.circumference();
        double height = (y2 - y1) * POSTS;
        // one budget for both rings and the posts
        double step = Math.max(0.5, (ring * 2 + height) / MAX_POINTS);
        int points = Math.max(16, (int) (ring / step));
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            double x = c.x() + Math.cos(a) * c.radius(), z = c.z() + Math.sin(a) * c.radius();
            point(player, eye, x, y1, z, dust);
            point(player, eye, x, y2, z, dust);
        }
        // a ring at your own height so the edge is visible from inside
        double yFeet = Math.floor(eye.getY()) + 0.1;
        if (yFeet > y1 + 1 && yFeet < y2 - 1) {
            for (int i = 0; i < points; i++) {
                double a = Math.PI * 2 * i / points;
                point(player, eye, c.x() + Math.cos(a) * c.radius(), yFeet, c.z() + Math.sin(a) * c.radius(), dust);
            }
        }
        for (int p = 0; p < POSTS; p++) {
            double a = Math.PI * 2 * p / POSTS;
            line(player, eye, c.x() + Math.cos(a) * c.radius(), y1, c.z() + Math.sin(a) * c.radius(), 0, 1, 0, y2 - y1, step, dust);
        }
        point(player, eye, c.x(), y1 + 0.2, c.z(), dust);
    }

    private void box(Player player, Cuboid c, Particle.DustOptions dust) {
        box(player, c, dust, 0);
    }

    private void box(Player player, Cuboid c, Particle.DustOptions dust, double fixedStep) {
        double x1 = c.minX(), y1 = c.minY(), z1 = c.minZ();
        double x2 = c.maxX() + 1, y2 = c.maxY() + 1, z2 = c.maxZ() + 1;

        // spread a fixed budget of points over all 12 edges so huge arenas don't flood the client
        double edges = 4 * ((x2 - x1) + (y2 - y1) + (z2 - z1));
        double step = fixedStep > 0 ? fixedStep : Math.max(0.5, edges / MAX_POINTS);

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
        for (double d = 0; d <= length; d += step) point(player, eye, x + dx * d, y + dy * d, z + dz * d, dust);
    }

    private void point(Player player, Location eye, double x, double y, double z, Particle.DustOptions dust) {
        double ex = x - eye.getX(), ey = y - eye.getY(), ez = z - eye.getZ();
        if (ex * ex + ey * ey + ez * ez > VIEW_SQ) return;
        player.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, dust);
    }

    private void pillar(Player player, Spot s, Particle.DustOptions dust, double height) {
        if (!s.world().equals(player.getWorld().getName()) || s.distanceSquared(player.getLocation()) > VIEW_SQ) return;
        for (double h = 0; h <= height; h += 0.4) {
            player.spawnParticle(Particle.DUST, s.x(), s.y() + h, s.z(), 1, 0, 0, 0, 0, dust);
        }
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
