package dev.macronis.radahn.arena;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/**
 * An area inside one world: a block box or an upright cylinder. Immutable, safe to share
 * between region threads.
 */
public sealed interface Zone permits Cuboid, Circle {

    String world();

    int minY();

    int maxY();

    boolean contains(double x, double y, double z);

    default boolean contains(Location loc) {
        return loc.getWorld() != null && loc.getWorld().getName().equals(world())
                && contains(loc.getX(), loc.getY(), loc.getZ());
    }

    /** Block coords, true when the block's centre is inside. */
    default boolean containsBlock(int x, int y, int z) {
        return contains(x + 0.5, y + 0.5, z + 0.5);
    }

    /** The smallest block box around it, for snapshots, chunk lists and quick distance checks. */
    Cuboid bounds();

    Vector center();

    /** Whether the column at x/z is inside, ignoring height. */
    boolean coversXZ(double x, double z);

    /**
     * Bounces a moving point off the inside of the walls and the ceiling.
     * Changes {@code v} and returns true when the next step would have left the zone.
     */
    boolean reflect(Location at, Vector v);

    /** True if {@code other} sits completely inside this one. */
    default boolean encloses(Zone other) {
        if (!world().equals(other.world()) || other.minY() < minY() || other.maxY() > maxY()) return false;
        return switch (other) {
            case Cuboid c -> coversXZ(c.minX(), c.minZ()) && coversXZ(c.maxX() + 1, c.minZ())
                    && coversXZ(c.minX(), c.maxZ() + 1) && coversXZ(c.maxX() + 1, c.maxZ() + 1);
            case Circle o -> switch (this) {
                case Cuboid c -> o.x() - o.radius() >= c.minX() && o.x() + o.radius() <= c.maxX() + 1
                        && o.z() - o.radius() >= c.minZ() && o.z() + o.radius() <= c.maxZ() + 1;
                case Circle me -> Math.hypot(o.x() - me.x(), o.z() - me.z()) + o.radius() <= me.radius() + 1e-6;
            };
        };
    }

    default boolean intersects(Zone other) {
        if (!world().equals(other.world()) || other.minY() > maxY() || other.maxY() < minY()) return false;
        if (this instanceof Cuboid a && other instanceof Cuboid b) {
            return a.minX() <= b.maxX() && a.maxX() >= b.minX() && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
        }
        if (this instanceof Circle a && other instanceof Circle b) {
            return Math.hypot(a.x() - b.x(), a.z() - b.z()) < a.radius() + b.radius();
        }
        Circle c = this instanceof Circle x ? x : (Circle) other;
        Cuboid b = this instanceof Cuboid x ? x : (Cuboid) other;
        double nx = Math.max(b.minX(), Math.min(c.x(), b.maxX() + 1));
        double nz = Math.max(b.minZ(), Math.min(c.z(), b.maxZ() + 1));
        return Math.hypot(c.x() - nx, c.z() - nz) < c.radius();
    }

    /** Squared distance from a point to the zone's bounds, 0 if inside. */
    default double distanceSquared(double x, double y, double z) {
        return bounds().distanceSquared(x, y, z);
    }

    String serialize();

    static Zone parse(String world, String raw) {
        return raw.startsWith("circle:") ? Circle.parse(world, raw) : Cuboid.parse(world, raw);
    }
}
