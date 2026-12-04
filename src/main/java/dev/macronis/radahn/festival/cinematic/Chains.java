package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.cinematic.stage.Impact;
import dev.macronis.radahn.festival.cinematic.stage.ShardBurst;
import dev.macronis.radahn.festival.cinematic.stage.Stage;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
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
 * Bonds of light holding each fighter down until the blast. Glowing chain displays spawned
 * at the player's feet, so they live in the player's own region the whole time.
 */
public final class Chains {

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
        var pal = plugin.messages().palette();

        double base = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        List<Link> links = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = base + i * (Math.PI * 2 / count);
            Vector3f anchor = new Vector3f((float) Math.cos(angle) * REACH, 0.02f, (float) Math.sin(angle) * REACH);
            Vector3f dir = new Vector3f(WAIST).sub(anchor);
            float length = dir.length();
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize());
            double t = i / (double) Math.max(1, count - 1);
            float pitch = 0.7f + 0.1f * i;

            BlockDisplay d = world.spawn(feet, BlockDisplay.class, e -> {
                plugin.stages().own(e);
                e.setBlock(Material.IRON_CHAIN.createBlockData());
                e.setGlowing(true);
                e.setGlowColorOverride(pal.along(t));
                e.setBrightness(new Display.Brightness(15, 15));
                e.setTransformationMatrix(matrix(anchor, rot, 0.01f));
            });
            links.add(new Link(d, anchor, rot, length));
            // grow out of the ground, one after another
            plugin.tasks().entityLater(d, 1 + i * 2L, () -> {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(6);
                d.setTransformationMatrix(matrix(anchor, rot, length));
                world.playSound(feet, Sound.BLOCK_CHAIN_PLACE, 0.9f, pitch);
            });
        }

        world.playSound(feet, Sound.BLOCK_CHAIN_FALL, 1f, 0.5f);
        world.playSound(feet, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.4f);
        world.spawnParticle(Particle.END_ROD, feet.clone().add(0, 0.2, 0), 16, REACH * 0.6, 0.05, REACH * 0.6, 0.02);

        // light creeping up the links
        ScheduledTask shimmer = plugin.tasks().entityTimer(p, 5, 4, t -> {
            double phase = (System.currentTimeMillis() % 1200) / 1200.0;
            for (Link l : links) {
                Vector3f point = new Vector3f(WAIST).sub(l.anchor).mul((float) phase).add(l.anchor);
                world.spawnParticle(Particle.DUST_COLOR_TRANSITION, feet.getX() + point.x, feet.getY() + point.y, feet.getZ() + point.z,
                        1, 0.04, 0.04, 0.04, 0, pal.fade(0.9f));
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
                plugin.stages().remove(d);
                continue;
            }
            Vector3f out = new Vector3f(l.anchor).normalize().mul(3.8f).add(0, 1.4f + rnd.nextFloat(), 0);
            Quaternionf spin = new Quaternionf(l.rot).rotateLocalX(rnd.nextFloat() * 3f).rotateLocalZ(rnd.nextFloat() * 3f);
            Matrix4f flung = matrix(out, spin, l.length * 0.4f);
            plugin.tasks().entity(d, () -> {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(12);
                d.setTransformationMatrix(flung);
                plugin.tasks().entityLater(d, 14, () -> plugin.stages().remove(d));
            });
        }
    }

    /** The blast, on the player's thread. Chains go first, then the light. */
    public void blast(Player p) {
        release(p.getUniqueId(), true);
        Location at = p.getLocation();
        Stage stage = plugin.stages().at(at, 60);
        stage.at(1, () -> {
            var pal = stage.palette();
            stage.world().spawnParticle(Particle.FLASH, stage.anchor().add(0, 1, 0), 1, 0, 0, 0, 0, pal.bukkit(pal.primary()));
            stage.world().spawnParticle(Particle.END_ROD, stage.anchor().add(0, 1, 0), 30, 0.3, 0.5, 0.3, 0.2);
            stage.world().playSound(stage.anchor(), Sound.BLOCK_CHAIN_BREAK, 1.5f, 0.5f);
            stage.world().playSound(stage.anchor(), Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1.2f, 0.6f);
            Impact.shockwave(stage, 3, 3.6, 2);
            ShardBurst.launch(stage, 4, 0.25, 28);
        });
        stage.start();
        p.setVelocity(new Vector(0, 0.35, 0));
        p.playHurtAnimation(ThreadLocalRandom.current().nextFloat() * 360f);
    }

    public void clear() {
        for (UUID id : List.copyOf(bound.keySet())) release(id, false);
    }

    // the chain model runs along Y through the middle of the block, so centre it first
    static Matrix4f matrix(Vector3f at, Quaternionf rot, float length) {
        return new Matrix4f()
                .translate(at)
                .rotate(rot)
                .scale(0.55f, length, 0.55f)
                .translate(-0.5f, 0, -0.5f);
    }
}
