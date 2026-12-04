package dev.macronis.radahn.arena;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.Locale;

/** An upright cylinder: centre, radius, and an inclusive block range of heights. */
public record Circle(String world, double x, double z, double radius, int minY, int maxY) implements Zone {

    /** Centred on the block someone is standing on. */
    public static Circle at(Location center, double radius, int minY, int maxY) {
        return new Circle(center.getWorld().getName(), center.getBlockX() + 0.5, center.getBlockZ() + 0.5,
                radius, Math.min(minY, maxY), Math.max(minY, maxY));
    }

    @Override
    public boolean contains(double px, double py, double pz) {
        return py >= minY && py < maxY + 1 && coversXZ(px, pz);
    }

    @Override
    public boolean coversXZ(double px, double pz) {
        double dx = px - x, dz = pz - z;
        return dx * dx + dz * dz <= radius * radius;
    }

    @Override
    public Cuboid bounds() {
        return new Cuboid(world, (int) Math.floor(x - radius), minY, (int) Math.floor(z - radius),
                (int) Math.floor(x + radius), maxY, (int) Math.floor(z + radius));
    }

    @Override
    public Vector center() {
        return new Vector(x, (minY + maxY + 1) / 2.0, z);
    }

    /** Mirror off the curved wall along its normal, and off the ceiling. */
    @Override
    public boolean reflect(Location at, Vector v) {
        double nx = at.getX() + v.getX(), nz = at.getZ() + v.getZ(), ny = at.getY() + v.getY();
        boolean hit = false;
        double dx = nx - x, dz = nz - z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist > radius && dist > 1e-6) {
            double ux = dx / dist, uz = dz / dist;
            double dot = v.getX() * ux + v.getZ() * uz;
            if (dot > 0) {
                v.setX(v.getX() - 2 * dot * ux);
                v.setZ(v.getZ() - 2 * dot * uz);
                hit = true;
            }
        }
        if (ny > maxY + 1) {
            v.setY(-Math.abs(v.getY()));
            hit = true;
        }
        return hit;
    }

    /** Points on the wall's edge, for outlines. */
    public double circumference() {
        return 2 * Math.PI * radius;
    }

    @Override
    public String serialize() {
        return String.format(Locale.ROOT, "circle:%.2f,%.2f,%.2f,%d,%d", x, z, radius, minY, maxY);
    }

    public static Circle parse(String world, String raw) {
        String[] p = raw.substring("circle:".length()).split(",");
        return new Circle(world, Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim()),
                Double.parseDouble(p[2].trim()), Integer.parseInt(p[3].trim()), Integer.parseInt(p[4].trim()));
    }
}
