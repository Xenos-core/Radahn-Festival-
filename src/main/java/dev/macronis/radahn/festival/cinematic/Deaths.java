package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.cinematic.stage.Blade;
import dev.macronis.radahn.festival.cinematic.stage.Impact;
import dev.macronis.radahn.festival.cinematic.stage.Label;
import dev.macronis.radahn.festival.cinematic.stage.Replica;
import dev.macronis.radahn.festival.cinematic.stage.ShardBurst;
import dev.macronis.radahn.festival.cinematic.stage.Stage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The two ways out that aren't winning. Starfall: the greatsword comes down on the body
 * as a meteor of light. Fleeing: chains of light come up and drag the body under.
 */
public final class Deaths {

    private static final int BLADE_AT = 6;
    private static final int FALL = 22;
    private static final int HIT = BLADE_AT + FALL;

    private final RadahnFestival plugin;

    public Deaths(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Victim's thread, while their gear is still on them. */
    public void starfall(Player victim) {
        Location at = victim.getLocation();
        at.setPitch(0);
        starfall(at, Replica.of(victim));
    }

    /** Runs on {@code at}'s region from here on. */
    public void starfall(Location at, Replica who) {
        Stage stage = plugin.stages().at(at, 120);
        Mannequin[] body = new Mannequin[1];
        Label label = new Label(stage, 2.7f, 1.1f);
        Blade blade = new Blade(stage, 22f, 4.2f, FALL);
        var pal = stage.palette();

        stage.at(1, () -> {
            body[0] = who.spawn(stage, stage.anchor(), 40f);
            label.show(plugin.messages().get("cinematic.label-slain", Placeholder.unparsed("player", who.name())));
            stage.world().playSound(stage.anchor(), Sound.BLOCK_BEACON_ACTIVATE, 1.2f, 0.6f);
            stage.world().playSound(stage.anchor(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 0.6f);
        });
        // a closing ring on the ground marks where it will land
        stage.every(age -> {
            if (age >= HIT) return false;
            double r = 3.2 * (1 - age / (double) HIT) + 0.4;
            Location base = stage.anchor().add(0, 0.1, 0);
            for (int i = 0; i < 18; i++) {
                double a = age * 0.12 + i * Math.PI * 2 / 18;
                stage.world().spawnParticle(Particle.DUST, base.getX() + Math.cos(a) * r, base.getY(), base.getZ() + Math.sin(a) * r,
                        1, 0, 0, 0, 0, pal.dustAlong(age / (double) HIT, 1.1f));
            }
            return true;
        });
        stage.at(BLADE_AT, blade::drop);
        stage.at(HIT, () -> {
            label.hold();
            if (body[0] != null) {
                stage.world().spawnParticle(Particle.SOUL, body[0].getLocation().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.05);
                stage.despawn(body[0]);
            }
            Impact.play(stage, 1.0);
            ShardBurst.launch(stage, 14, 0.38, 40);
            blade.settle(48);
            stage.world().playSound(stage.anchor(), Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f, 1.4f);
        });
        // blue fire where they fell
        stage.every(age -> {
            if (age < HIT) return true;
            Location base = stage.anchor();
            stage.world().spawnParticle(Particle.SOUL_FIRE_FLAME, base, 4, 0.7, 0.05, 0.7, 0.02);
            if (age % 4 == 0) stage.world().spawnParticle(Particle.DUST_COLOR_TRANSITION, base.clone().add(0, 0.3, 0),
                    5, 0.6, 0.2, 0.6, 0, pal.fade(1.2f));
            return age < HIT + 44;
        });
        stage.at(HIT + 38, () -> label.hide(6));
        stage.at(HIT + 50, stage::end);
        stage.start();
    }

    /** Player thread, before their gear drops so the copy still wears it. */
    public void rip(Player p) {
        Location at = p.getLocation();
        at.setPitch(0);
        rip(at, Replica.of(p));
    }

    public void rip(Location at, Replica who) {
        Stage stage = plugin.stages().at(at, 80);
        Mannequin[] body = new Mannequin[1];
        List<BlockDisplay> links = new ArrayList<>();
        List<Matrix4f> full = new ArrayList<>();
        Label label = new Label(stage, 2.6f, 1f);
        var pal = stage.palette();
        BlockData[] ground = new BlockData[1];

        stage.at(1, () -> {
            Location flat = stage.anchor();
            flat.setYaw(0);
            ground[0] = flat.clone().subtract(0, 1, 0).getBlock().getBlockData();
            body[0] = who.spawn(stage, stage.anchor(), 25f);
            label.show(plugin.messages().get("cinematic.label-fled", Placeholder.unparsed("player", who.name())));

            Vector3f waist = new Vector3f(0, 1.1f, 0);
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2 + Math.PI / 4;
                Vector3f anchor = new Vector3f((float) Math.cos(a) * 1.4f, -0.3f, (float) Math.sin(a) * 1.4f);
                Vector3f dir = new Vector3f(waist).sub(anchor);
                float len = dir.length();
                Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize());
                full.add(Chains.matrix(anchor, rot, len));
                links.add(stage.spawn(flat, BlockDisplay.class, d -> {
                    d.setBlock(Material.IRON_CHAIN.createBlockData());
                    d.setGlowing(true);
                    d.setGlowColorOverride(pal.bukkit(pal.secondary()));
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTransformationMatrix(Chains.matrix(anchor, rot, 0.01f));
                }));
            }
            stage.world().playSound(stage.anchor(), Sound.BLOCK_CHAIN_FALL, 1.5f, 0.5f);
            stage.world().playSound(stage.anchor(), Sound.ENTITY_WARDEN_EMERGE, 1f, 1.3f);
            stage.world().spawnParticle(Particle.BLOCK, stage.anchor(), 40, 0.8, 0.1, 0.8, 0.1, ground[0]);
        });
        // the chains shoot up and wrap the waist
        stage.at(2, () -> {
            for (int i = 0; i < links.size(); i++) {
                BlockDisplay d = links.get(i);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(5);
                d.setTransformationMatrix(full.get(i));
            }
            stage.world().playSound(stage.anchor(), Sound.BLOCK_CHAIN_PLACE, 1.4f, 0.6f);
        });
        // then pull
        stage.at(10, () -> {
            for (int i = 0; i < links.size(); i++) {
                BlockDisplay d = links.get(i);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(18);
                d.setTransformationMatrix(new Matrix4f().translate(0, -2.4f, 0).mul(full.get(i)));
            }
            label.hold();
            Impact.shake(stage, 8, 2);
        });
        stage.every(age -> {
            if (age < 10) return true;
            Mannequin m = body[0];
            if (m != null && m.isValid()) m.teleportAsync(m.getLocation().subtract(0, 0.13, 0));
            if (ground[0] != null) stage.world().spawnParticle(Particle.BLOCK, stage.anchor(), 6, 0.4, 0.05, 0.4, 0.05, ground[0]);
            stage.world().spawnParticle(Particle.SOUL, stage.anchor(), 1, 0.3, 0.1, 0.3, 0.02);
            stage.world().spawnParticle(Particle.DUST, stage.anchor().add(0, 0.2, 0), 2, 0.5, 0.1, 0.5, 0, pal.dustAlong(age / 28.0, 1.2f));
            return age < 28;
        });
        stage.at(28, () -> {
            if (body[0] != null) stage.despawn(body[0]);
            label.hide(5);
            stage.world().playSound(stage.anchor(), Sound.ENTITY_WARDEN_DIG, 1f, 0.8f);
            Impact.shockwave(stage, 3, 2.8, 2);
        });
        stage.at(36, stage::end);
        stage.start();
    }
}
