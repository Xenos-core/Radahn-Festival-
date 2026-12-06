package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.cinematic.stage.Displays;
import dev.macronis.radahn.festival.cinematic.stage.Impact;
import dev.macronis.radahn.festival.cinematic.stage.Label;
import dev.macronis.radahn.festival.cinematic.stage.ShardBurst;
import dev.macronis.radahn.festival.cinematic.stage.Stage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lifted into the air inside a turning halo of shards, five judgments of light,
 * then thrown out. The removal itself is the caller's job, this only does the show.
 */
public final class BanRitual {

    private static final int GATHER = 40;
    private static final int STRIKES = 5;
    private static final int GAP = 8;
    private static final int END = GATHER + STRIKES * GAP;
    private static final int HALO = 10;

    private final RadahnFestival plugin;
    private final Set<UUID> floating = ConcurrentHashMap.newKeySet();

    public BanRitual(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Player thread. {@code after} runs on the player's thread once the last strike lands. */
    public void play(Player p, Runnable after) {
        Location hover = p.getLocation().add(0, 1.6, 0);
        hover.setPitch(0);
        floating.add(p.getUniqueId());
        p.setGravity(false);
        stage(hover, p.getName());

        int[] t = {0};
        plugin.tasks().entityTimer(p, 1, 1, task -> {
            t[0]++;
            Location now = p.getLocation();
            if (now.distanceSquared(hover) > 0.04) {
                hover.setYaw(now.getYaw());
                hover.setPitch(now.getPitch());
                p.teleportAsync(hover, PlayerTeleportEvent.TeleportCause.PLUGIN);
            }
            p.setVelocity(new Vector());
            if (t[0] > GATHER && (t[0] - GATHER) % GAP == 0) {
                p.playHurtAnimation((float) Math.toDegrees(angle((t[0] - GATHER) / GAP)));
            }
            if (t[0] >= END) {
                task.cancel();
                land(p);
                after.run();
            }
        }, () -> land(p));
    }

    /** Gives gravity back if they're mid-ritual. Player thread. */
    public void land(Player p) {
        if (floating.remove(p.getUniqueId())) p.setGravity(true);
    }

    private void stage(Location hover, String name) {
        Stage stage = plugin.stages().at(hover, END + 60);
        Label label = new Label(stage, 1.6f, 1.1f);
        List<ItemDisplay> halo = new ArrayList<>();
        var pal = stage.palette();

        stage.at(1, () -> {
            label.show(plugin.messages().get("cinematic.label-banished", Placeholder.unparsed("player", name)));
            for (int i = 0; i < HALO; i++) {
                double t = i / (double) HALO;
                Material shard = i % 2 == 0 ? Material.AMETHYST_SHARD : Material.ECHO_SHARD;
                halo.add(stage.spawn(ItemDisplay.class, d -> {
                    d.setItemStack(new ItemStack(shard));
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setGlowing(true);
                    d.setGlowColorOverride(pal.along(t));
                    Displays.pose(d, new Vector3f(), new Quaternionf(), 0.01f, 0);
                }));
            }
            stage.world().playSound(stage.anchor(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.5f, 0.5f);
            stage.world().playSound(stage.anchor(), Sound.BLOCK_BEACON_DEACTIVATE, 1f, 0.6f);
        });
        // the halo opens up, then turns faster and faster
        stage.every(age -> {
            if (age % 2 != 0) return age < END;
            double open = Displays.easeOut(age / 14.0);
            double turn = age * (0.06 + age * 0.0012);
            for (int i = 0; i < halo.size(); i++) {
                double a = turn + i * Math.PI * 2 / halo.size();
                float r = (float) (1.8 * open);
                float y = (float) (Math.sin(age * 0.15 + i) * 0.25);
                Quaternionf face = new Quaternionf().rotateY((float) -a).rotateZ((float) Math.toRadians(45));
                Displays.pose(halo.get(i), new Vector3f((float) Math.cos(a) * r, y, (float) Math.sin(a) * r), face, (float) (0.7 * open), 2);
            }
            Location c = stage.anchor();
            stage.world().spawnParticle(Particle.ENCHANT, c, 6, 1.2, 0.6, 1.2, 0.6);
            stage.world().spawnParticle(Particle.DUST, c.clone().add(0, -1.5, 0), 3, 1.2, 0.02, 1.2, 0, pal.dustAlong(age / (double) END, 1.2f));
            return age < END;
        });
        for (int n = 1; n <= STRIKES; n++) {
            int strike = n;
            stage.at(GATHER + n * GAP, () -> strike(stage, strike));
        }
        stage.at(END, () -> {
            label.hold();
            for (ItemDisplay d : halo) {
                if (d.isValid()) Displays.pose(d, new Vector3f(d.getTransformation().getTranslation()).mul(3.5f), new Quaternionf(), 0.01f, 10);
            }
            Impact.play(stage, 0.9);
            ShardBurst.launch(stage, 12, 0.32, 36);
        });
        stage.at(END + 30, () -> label.hide(6));
        stage.at(END + 40, stage::end);
        stage.start();
    }

    // each judgment comes from a different side, as a beam of light
    private void strike(Stage stage, int n) {
        Location target = stage.anchor();
        double a = angle(n);
        Location from = target.clone().add(Math.cos(a) * 7, 1.5, Math.sin(a) * 7);
        Vector step = target.toVector().subtract(from.toVector()).multiply(1 / 14.0);
        Location point = from.clone();
        var pal = stage.palette();
        for (int i = 0; i < 14; i++) {
            stage.world().spawnParticle(Particle.DUST, point, 2, 0.05, 0.05, 0.05, 0, pal.dustAlong(i / 14.0, 1.6f));
            if (i % 2 == 0) stage.world().spawnParticle(Particle.END_ROD, point, 1, 0, 0, 0, 0.01);
            point.add(step);
        }
        stage.world().spawnParticle(Particle.SONIC_BOOM, target, 1);
        stage.world().spawnParticle(Particle.FLASH, target, 1, 0, 0, 0, 0, pal.bukkit(pal.accent()));
        stage.world().playSound(target, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.6f, 0.9f + n * 0.08f);
        Impact.shake(stage, 10, 1);
    }

    private static double angle(int n) {
        return n * (Math.PI * 2 / STRIKES);
    }
}
