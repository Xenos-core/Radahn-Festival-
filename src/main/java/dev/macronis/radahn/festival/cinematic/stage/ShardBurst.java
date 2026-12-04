package dev.macronis.radahn.festival.cinematic.stage;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Astral shards thrown out of an impact: gravity, drag, a bounce or two on the floor, tumbling,
 * then they shrink away. The entities sit at the anchor and only their translation moves.
 */
public final class ShardBurst {

    private static final Material[] SHARDS = {Material.AMETHYST_SHARD, Material.ECHO_SHARD, Material.PRISMARINE_CRYSTALS,
            Material.AMETHYST_SHARD, Material.PRISMARINE_SHARD};
    private static final double REACH = 12;
    private static final double GRAVITY = 0.045;
    private static final double DRAG = 0.96;
    private static final double BOUNCE = 0.35;

    private ShardBurst() {
    }

    public static void launch(Stage stage, int count, double speed, int life) {
        double floor = floorAt(stage);
        for (int i = 0; i < count; i++) {
            Shard s = new Shard(stage, floor, speed, life);
            s.spawn();
            stage.every(s::tick);
        }
    }

    /** Ground under the anchor, read once. */
    private static double floorAt(Stage stage) {
        Location a = stage.anchor();
        World w = stage.world();
        for (int y = a.getBlockY(); y > a.getBlockY() - 6 && y > w.getMinHeight(); y--) {
            Block b = w.getBlockAt(a.getBlockX(), y, a.getBlockZ());
            if (!b.isPassable()) return b.getBoundingBox().getMaxY();
        }
        return a.getY();
    }

    private static final class Shard {
        private final Stage stage;
        private final double floor;
        private final int life;
        private final float size;
        private final Quaternionf rot = new Quaternionf();
        private final Vector3f axis;
        private float spin;
        private double x, y, z, vx, vy, vz;
        private boolean resting;
        private ItemDisplay display;

        Shard(Stage stage, double floor, double speed, int life) {
            this.stage = stage;
            this.floor = floor - stage.anchor().getY() + 0.05;
            var r = stage.random();
            this.life = life + r.nextInt(12);
            this.size = 0.45f + r.nextFloat() * 0.5f;
            y = 0.5 + r.nextDouble() * 0.5;
            double a = r.nextDouble(Math.PI * 2);
            double s = speed * (0.4 + r.nextDouble() * 0.7);
            vx = Math.cos(a) * s;
            vz = Math.sin(a) * s;
            vy = 0.35 + r.nextDouble() * 0.45;
            axis = new Vector3f(r.nextFloat() - 0.5f, r.nextFloat() - 0.5f, r.nextFloat() - 0.5f);
            if (axis.lengthSquared() < 1e-4f) axis.set(0, 1, 0);
            axis.normalize();
            spin = 0.25f + r.nextFloat() * 0.45f;
        }

        void spawn() {
            var pal = stage.palette();
            Material type = SHARDS[stage.random().nextInt(SHARDS.length)];
            display = stage.spawn(ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(type));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setViewRange(1.2f);
                d.setGlowing(true);
                d.setGlowColorOverride(pal.along(stage.random().nextDouble()));
                Displays.pose(d, at(), rot, size, 0);
            });
        }

        boolean tick(int age) {
            if (display == null || !display.isValid()) return false;
            if (age >= life) {
                stage.despawn(display);
                return false;
            }
            if (!resting) move();
            float scale = size;
            int fade = 10;
            if (age > life - fade) scale *= Math.max(0.01f, (life - age) / (float) fade);
            if (!resting || age > life - fade) Displays.pose(display, at(), rot, scale, 1);
            return true;
        }

        private void move() {
            vy -= GRAVITY;
            vx *= DRAG;
            vy *= DRAG;
            vz *= DRAG;
            x = Math.max(-REACH, Math.min(REACH, x + vx));
            z = Math.max(-REACH, Math.min(REACH, z + vz));
            y += vy;
            rot.rotateAxis(spin, axis.x, axis.y, axis.z);
            if (y <= floor && vy < 0) {
                y = floor;
                vy = -vy * BOUNCE;
                vx *= 0.6;
                vz *= 0.6;
                spin *= 0.5f;
                if (Math.abs(vy) < 0.07 && Math.abs(vx) < 0.03 && Math.abs(vz) < 0.03) {
                    resting = true;
                    rot.identity().rotateY(stage.random().nextFloat() * 6.28f).rotateX((float) Math.toRadians(90));
                }
            }
        }

        private Vector3f at() {
            return new Vector3f((float) x, (float) y, (float) z);
        }
    }
}
