package dev.macronis.radahn.arena;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

/**
 * Block-aligned box in one world. Min/max are inclusive block coords.
 * Immutable, so it can be shared across region threads freely.
 */
public record Cuboid(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) implements Zone {

    public static Cuboid of(Location a, Location b) {
        if (!a.getWorld().equals(b.getWorld())) {
            throw new IllegalArgumentException("corners are in different worlds");
        }
        return new Cuboid(a.getWorld().getName(),
                Math.min(a.getBlockX(), b.getBlockX()), Math.min(a.getBlockY(), b.getBlockY()), Math.min(a.getBlockZ(), b.getBlockZ()),
                Math.max(a.getBlockX(), b.getBlockX()), Math.max(a.getBlockY(), b.getBlockY()), Math.max(a.getBlockZ(), b.getBlockZ()));
    }

    @Override
    public boolean contains(double x, double y, double z) {
        return x >= minX && x < maxX + 1
                && y >= minY && y < maxY + 1
                && z >= minZ && z < maxZ + 1;
    }

    @Override
    public boolean containsBlock(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    @Override
    public boolean coversXZ(double x, double z) {
        return x >= minX && x <= maxX + 1 && z >= minZ && z <= maxZ + 1;
    }

    @Override
    public Cuboid bounds() {
        return this;
    }

    /** Flat walls: flip whichever axis would cross one. */
    @Override
    public boolean reflect(Location at, Vector v) {
        double nx = at.getX() + v.getX(), ny = at.getY() + v.getY(), nz = at.getZ() + v.getZ();
        boolean hit = false;
        if (nx < minX || nx > maxX + 1) { v.setX(-v.getX()); hit = true; }
        if (nz < minZ || nz > maxZ + 1) { v.setZ(-v.getZ()); hit = true; }
        if (ny > maxY + 1) { v.setY(-Math.abs(v.getY())); hit = true; }
        return hit;
    }

    public int sizeX() { return maxX - minX + 1; }
    public int sizeY() { return maxY - minY + 1; }
    public int sizeZ() { return maxZ - minZ + 1; }

    public long volume() {
        return (long) sizeX() * sizeY() * sizeZ();
    }

    @Override
    public Vector center() {
        return new Vector((minX + maxX + 1) / 2.0, (minY + maxY + 1) / 2.0, (minZ + maxZ + 1) / 2.0);
    }

    public Location centerIn(World w) {
        return center().toLocation(w);
    }

    @Override
    public double distanceSquared(double x, double y, double z) {
        double dx = Math.max(0, Math.max(minX - x, x - (maxX + 1)));
        double dy = Math.max(0, Math.max(minY - y, y - (maxY + 1)));
        double dz = Math.max(0, Math.max(minZ - z, z - (maxZ + 1)));
        return dx * dx + dy * dy + dz * dz;
    }

    // chunk range, handy for regeneration and entity sweeps
    public int minChunkX() { return minX >> 4; }
    public int maxChunkX() { return maxX >> 4; }
    public int minChunkZ() { return minZ >> 4; }
    public int maxChunkZ() { return maxZ >> 4; }

    @Override
    public String serialize() {
        return minX + "," + minY + "," + minZ + ";" + maxX + "," + maxY + "," + maxZ;
    }

    public static Cuboid parse(String world, String raw) {
        String[] halves = raw.split(";");
        String[] a = halves[0].split(",");
        String[] b = halves[1].split(",");
        return new Cuboid(world,
                Integer.parseInt(a[0].trim()), Integer.parseInt(a[1].trim()), Integer.parseInt(a[2].trim()),
                Integer.parseInt(b[0].trim()), Integer.parseInt(b[1].trim()), Integer.parseInt(b[2].trim()));
    }
}
