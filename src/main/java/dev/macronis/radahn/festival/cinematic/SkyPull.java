package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.cinematic.stage.Impact;
import dev.macronis.radahn.festival.cinematic.stage.Stage;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.function.BooleanSupplier;

/**
 * The sky takes them: a slow lift inside a spiral of light, the world goes dark,
 * and they land on their entry point with a ring rolling out from their feet.
 */
public final class SkyPull {

    private final RadahnFestival plugin;

    public SkyPull(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Player thread. {@code landed} runs on the player's thread once they're in the arena. */
    public void pull(Player p, Location dest, int liftTicks, Runnable landed) {
        pull(p, dest, liftTicks, () -> true, landed);
    }

    /** Same, but nothing happens after the lift once {@code still} turns false. Cancel the returned task to stop it. */
    public ScheduledTask pull(Player p, Location dest, int liftTicks, BooleanSupplier still, Runnable landed) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, liftTicks + 5, 1, false, false, false));
        p.setVelocity(new Vector(0, 0.45, 0));
        p.playSound(p, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.7f);
        p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 0.5f);
        var pal = plugin.messages().palette();

        int[] ticks = {0};
        return plugin.tasks().entityTimer(p, 1, 1, task -> {
            ticks[0]++;
            Location at = p.getLocation();
            // two strands of light winding up around them
            for (int s = 0; s < 2; s++) {
                double a = ticks[0] * 0.35 + s * Math.PI;
                double r = 0.9;
                p.getWorld().spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * r, at.getY() + 0.2, at.getZ() + Math.sin(a) * r,
                        1, 0, 0, 0, 0, pal.dustAlong(s, 1.3f));
            }
            if (ticks[0] % 2 == 0) {
                p.getWorld().spawnParticle(Particle.END_ROD, at.clone().add(0, 1, 0), 2, 0.3, 0.5, 0.3, 0.01);
                p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, at, 4, 0.3, 0.1, 0.3, 0.02);
            }
            if (ticks[0] < liftTicks) return;
            task.cancel();
            if (still.getAsBoolean()) black(p, dest, still, landed);
        });
    }

    private void black(Player p, Location dest, BooleanSupplier still, Runnable landed) {
        p.removePotionEffect(PotionEffectType.LEVITATION);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, false, false));
        p.playSound(p, Sound.BLOCK_PORTAL_TRAVEL, 0.25f, 1.6f);
        p.setFallDistance(0);
        p.teleportAsync(dest, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok ->
                plugin.tasks().entity(p, () -> {
                    if (!still.getAsBoolean()) return;
                    p.setFallDistance(0);
                    p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1f, 0.7f);
                    land(p.getLocation());
                    landed.run();
                }));
    }

    private void land(Location at) {
        Stage stage = plugin.stages().at(at, 30);
        stage.at(1, () -> {
            stage.world().spawnParticle(Particle.END_ROD, stage.anchor().add(0, 0.3, 0), 14, 0.2, 0.1, 0.2, 0.12);
            stage.world().playSound(stage.anchor(), Sound.BLOCK_AMETHYST_BLOCK_PLACE, 1f, 0.6f);
            Impact.shockwave(stage, 3, 2.6, 2);
        });
        stage.start();
    }
}
