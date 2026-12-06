package dev.macronis.radahn.festival.cinematic.stage;

import dev.macronis.radahn.config.Palette;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** The hit: a flash, rings of light rolling out over the ground, and the screen shaking for anyone close. */
public final class Impact {

    private Impact() {
    }

    /** {@code power} scales everything: 1 for a death, ~0.5 for a chain snapping. */
    public static void play(Stage stage, double power) {
        Location at = stage.anchor().add(0, 0.2, 0);
        World w = stage.world();
        Palette pal = stage.palette();

        w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, (float) (1.2 * power), 0.55f);
        w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, (float) (1.6 * power), 0.5f);
        w.playSound(at, Sound.ITEM_TRIDENT_THUNDER, (float) (0.8 * power), 1.3f);
        w.spawnParticle(Particle.FLASH, at.clone().add(0, 0.6, 0), 1, 0, 0, 0, 0, pal.bukkit(pal.primary()));
        w.spawnParticle(Particle.SONIC_BOOM, at.clone().add(0, 0.8, 0), 1);
        w.spawnParticle(Particle.END_ROD, at.clone().add(0, 0.6, 0), (int) (40 * power), 0.2, 0.4, 0.2, 0.25 * power);
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, (int) (30 * power), 0.5, 0.1, 0.5, 0.08);

        shockwave(stage, 5, 6.5 * power, 2);
        shake(stage, 12 * power, power >= 0.8 ? 4 : 2);
    }

    /** Rings that grow outward a little every {@code gap} ticks. */
    public static void shockwave(Stage stage, int rings, double radius, int gap) {
        Palette pal = stage.palette();
        double phase = stage.random().nextDouble(Math.PI * 2);
        for (int r = 1; r <= rings; r++) {
            int ring = r;
            stage.after(1 + (r - 1) * gap, () -> {
                double rad = radius * ring / rings;
                int points = Math.max(12, (int) (rad * 9));
                Location base = stage.anchor().add(0, 0.12, 0);
                var dust = pal.dustAlong(ring / (double) rings, 1.4f);
                for (int i = 0; i < points; i++) {
                    double a = phase + Math.PI * 2 * i / points;
                    double x = base.getX() + Math.cos(a) * rad, z = base.getZ() + Math.sin(a) * rad;
                    stage.world().spawnParticle(Particle.DUST, x, base.getY(), z, 1, 0, 0, 0, 0, dust);
                    if (i % 3 == 0) stage.world().spawnParticle(Particle.END_ROD, x, base.getY() + 0.1, z, 1, 0, 0.02, 0, 0.01);
                }
            });
        }
    }

    /** The hurt-camera tilt without damage, for the festival's fighters and stands. Each is checked on their own thread. */
    public static void shake(Stage stage, double radius, int pulses) {
        Location anchor = stage.anchor();
        World world = stage.world();
        double sq = radius * radius;
        var tasks = stage.plugin().tasks();
        for (var entry : stage.plugin().sessions().all()) {
            Player p = Bukkit.getPlayer(entry.uuid());
            if (p == null) continue;
            tasks.entity(p, () -> {
                Location l = p.getLocation();
                if (l.getWorld() != world || l.distanceSquared(anchor) > sq) return;
                for (int i = 0; i < pulses; i++) {
                    float yaw = stage.random().nextFloat() * 360f;
                    if (i == 0) p.playHurtAnimation(yaw);
                    else tasks.entityLater(p, i * 3L, () -> p.playHurtAnimation(yaw));
                }
            });
        }
    }
}
