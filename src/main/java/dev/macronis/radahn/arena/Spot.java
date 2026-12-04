package dev.macronis.radahn.arena;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Locale;

/**
 * A saved position. We keep the world by name so arenas load fine even if their
 * world comes up after us.
 */
public record Spot(String world, double x, double y, double z, float yaw, float pitch) {

    public static Spot of(Location loc) {
        // snap to the block centre, nobody wants to spawn half inside a wall
        return new Spot(loc.getWorld().getName(),
                loc.getBlockX() + 0.5, loc.getY(), loc.getBlockZ() + 0.5,
                Math.round(loc.getYaw() / 15f) * 15f, 0f);
    }

    public Location toLocation() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    public double distanceSquared(Location loc) {
        double dx = x - loc.getX(), dy = y - loc.getY(), dz = z - loc.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    public String serialize() {
        return String.format(Locale.ROOT, "%.2f,%.2f,%.2f,%.1f,%.1f", x, y, z, yaw, pitch);
    }

    public static Spot parse(String world, String raw) {
        String[] p = raw.split(",");
        return new Spot(world,
                Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                p.length > 3 ? Float.parseFloat(p[3]) : 0f,
                p.length > 4 ? Float.parseFloat(p[4]) : 0f);
    }
}
