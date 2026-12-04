package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Chains out of the ground holding each fighter down until the blast.
 * Built from block displays spawned at the player's feet, so they always live
 * in the player's own region and need no extra scheduling to move.
 */
public final class Chains {

    static final Particle.DustOptions RED = new Particle.DustOptions(Color.fromRGB(0xB3120F), 0.9f);
    private static final float REACH = 1.7f;
    private static final Vector3f WAIST = new Vector3f(0, 1.05f, 0);

    private record Link(BlockDisplay display, Vector3f anchor, Quaternionf rot, float length) {}

    private record Bound(List<Link> links, ScheduledTask shimmer) {}

    private final RadahnFestival plugin;
    private final Map<UUID, Bound> bound = new ConcurrentHashMap<>();

    public Chains(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    public boolean bound(UUID uuid) {
        return bound.containsKey(uuid);
    }

    /** Player thread. */
    public void bind(Player p, int count) {
        release(p.getUniqueId(), false);
        Location feet = p.getLocation();
        feet.setYaw(0);
        feet.setPitch(0);
        World world = p.getWorld();

        double base = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        List<Link> links = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = base + i * (Math.PI * 2 / count);
            Vector3f anchor = new Vector3f((float) Math.cos(angle) * REACH, 0.02f, (float) Math.sin(angle) * REACH);
            Vector3f dir = new Vector3f(WAIST).sub(anchor);
            float length = dir.length();
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize());

            BlockDisplay d = world.spawn(feet, BlockDisplay.class, e -> {
                e.setBlock(Material.IRON_CHAIN.createBlockData());
                e.setPersistent(false);
                e.setTransformationMatrix(matrix(anchor, rot, length));
            });
            links.add(new Link(d, anchor, rot, length));
        }

        world.playSound(feet, Sound.BLOCK_CHAIN_PLACE, 1.2f, 0.6f);
        world.playSound(feet, Sound.BLOCK_CHAIN_FALL, 1f, 0.5f);

        // faint red shimmer creeping up the links
        ScheduledTask shimmer = plugin.tasks().entityTimer(p, 5, 5, t -> {
            double phase = (System.currentTimeMillis() % 1000) / 1000.0;
            for (Link l : links) {
                Vector3f point = new Vector3f(WAIST).sub(l.anchor).mul((float) phase).add(l.anchor);
                world.spawnParticle(Particle.DUST, feet.getX() + point.x, feet.getY() + point.y, feet.getZ() + point.z,
                        1, 0.05, 0.05, 0.05, 0, RED);
            }
        });
        bound.put(p.getUniqueId(), new Bound(links, shimmer));
    }

    /**
     * Drops someone's chains. With {@code blast} the links snap and fly outward,
     * otherwise they just vanish. Safe from any thread.
     */
    public void release(UUID uuid, boolean blast) {
        Bound b = bound.remove(uuid);
        if (b == null) return;
        if (b.shimmer != null) b.shimmer.cancel();

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (Link l : b.links) {
            BlockDisplay d = l.display;
            if (!blast) {
                plugin.tasks().entity(d, d::remove);
                continue;
            }
            Vector3f out = new Vector3f(l.anchor).normalize().mul(3.5f).add(0, 1.2f + rnd.nextFloat(), 0);
            Quaternionf spin = new Quaternionf(l.rot).rotateLocalX(rnd.nextFloat() * 2.5f).rotateLocalZ(rnd.nextFloat() * 2.5f);
            Matrix4f flung = matrix(out, spin, l.length * 0.5f);
            plugin.tasks().entity(d, () -> {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(10);
                d.setTransformationMatrix(flung);
                plugin.tasks().entityLater(d, 12, d::remove);
            });
        }
    }

    /** The blast itself, on the player's thread. Chains go first, then the shockwave. */
    public void blast(Player p) {
        release(p.getUniqueId(), true);
        Location at = p.getLocation();
        World w = p.getWorld();
        w.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        w.spawnParticle(Particle.DUST, at.clone().add(0, 1, 0), 40, 1.2, 0.6, 1.2, 0, RED);
        w.spawnParticle(Particle.CRIT, at.clone().add(0, 1, 0), 30, 0.6, 0.6, 0.6, 0.6);
        w.playSound(at, Sound.BLOCK_CHAIN_BREAK, 1.5f, 0.5f);
        p.setVelocity(new Vector(0, 0.35, 0));
    }

    public void clear() {
        for (UUID id : List.copyOf(bound.keySet())) release(id, false);
    }

    // chain block model runs along Y through the middle of the block, so centre it first
    private static Matrix4f matrix(Vector3f at, Quaternionf rot, float length) {
        return new Matrix4f()
                .translate(at)
                .rotate(rot)
                .scale(0.55f, length, 0.55f)
                .translate(-0.5f, 0, -0.5f);
    }
}
