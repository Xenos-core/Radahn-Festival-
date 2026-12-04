package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/**
 * The red sky takes them: a slow lift with a particle trail, the world goes black,
 * and they wake up on their entry point.
 */
public final class SkyPull {

    private final RadahnFestival plugin;

    public SkyPull(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Player thread. {@code landed} runs on the player's thread once they're in the arena. */
    public void pull(Player p, Location dest, int liftTicks, Runnable landed) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, liftTicks + 5, 1, false, false, false));
        p.setVelocity(new Vector(0, 0.45, 0));
        p.playSound(p, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.6f);
        p.playSound(p, Sound.ITEM_TRIDENT_THUNDER, 0.4f, 0.5f);

        int[] ticks = {0};
        plugin.tasks().entityTimer(p, 1, 2, task -> {
            ticks[0] += 2;
            Location at = p.getLocation();
            p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, at, 10, 0.3, 0.1, 0.3, 0.02);
            p.getWorld().spawnParticle(Particle.DUST, at.add(0, 1, 0), 4, 0.4, 0.6, 0.4, 0,
                    Chains.RED);
            if (ticks[0] < liftTicks) return;
            task.cancel();
            black(p, dest, landed);
        });
    }

    private void black(Player p, Location dest, Runnable landed) {
        p.removePotionEffect(PotionEffectType.LEVITATION);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, false, false));
        p.setFallDistance(0);
        p.teleportAsync(dest, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok ->
                plugin.tasks().entity(p, () -> {
                    p.setFallDistance(0);
                    p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 1f, 0.5f);
                    landed.run();
                }));
    }
}
