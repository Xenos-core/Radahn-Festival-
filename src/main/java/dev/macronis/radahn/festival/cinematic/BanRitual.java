package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

/**
 * Lifted off the ground, enchanting runes circle, five sonic booms, thrown out.
 * The actual removal is the caller's job, this only does the show.
 */
public final class BanRitual {

    private static final int RUNES = 40;
    private static final int BOOMS = 5;
    private static final int BOOM_GAP = 8;

    private final RadahnFestival plugin;

    public BanRitual(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Player thread. {@code after} runs on the player's thread once the last boom lands. */
    public void play(Player p, Runnable after) {
        Location hover = p.getLocation().add(0, 1.6, 0);
        World w = p.getWorld();
        p.setGravity(false);
        w.playSound(hover, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.5f, 0.5f);
        w.playSound(hover, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 0.5f);

        int end = RUNES + BOOMS * BOOM_GAP;
        int[] t = {0};
        plugin.tasks().entityTimer(p, 1, 2, task -> {
            t[0] += 2;
            // hold them up there
            Location now = p.getLocation();
            if (now.distanceSquared(hover) > 0.04) {
                hover.setYaw(now.getYaw());
                hover.setPitch(now.getPitch());
                p.teleportAsync(hover, PlayerTeleportEvent.TeleportCause.PLUGIN);
            }
            p.setVelocity(new Vector());

            // two rings of runes turning opposite ways
            double spin = t[0] * 0.15;
            for (int i = 0; i < 8; i++) {
                double a = spin + i * Math.PI / 4;
                w.spawnParticle(Particle.ENCHANT, hover.getX() + Math.cos(a) * 1.6, hover.getY() + 0.2, hover.getZ() + Math.sin(a) * 1.6, 3, 0, 0, 0, 0.4);
                w.spawnParticle(Particle.ENCHANT, hover.getX() + Math.cos(-a) * 1.1, hover.getY() + 1.2, hover.getZ() + Math.sin(-a) * 1.1, 2, 0, 0, 0, 0.4);
            }

            if (t[0] > RUNES && (t[0] - RUNES) % BOOM_GAP == 0) boom(p, hover, w, (t[0] - RUNES) / BOOM_GAP);

            if (t[0] >= end) {
                task.cancel();
                p.setGravity(true);
                w.playSound(hover, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
                after.run();
            }
        });
    }

    private void boom(Player p, Location target, World w, int n) {
        // each boom comes from a different side
        double a = n * (Math.PI * 2 / BOOMS);
        Location from = target.clone().add(Math.cos(a) * 7, 0.5, Math.sin(a) * 7);
        Vector step = target.toVector().subtract(from.toVector()).multiply(1 / 7.0);
        Location point = from.clone();
        for (int i = 0; i < 7; i++) {
            w.spawnParticle(Particle.SONIC_BOOM, point, 1);
            point.add(step);
        }
        w.playSound(target, Sound.ENTITY_WARDEN_SONIC_BOOM, 2f, 1f);
        p.playHurtAnimation((float) Math.toDegrees(a));
    }
}
