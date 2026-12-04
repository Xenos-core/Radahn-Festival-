package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.cinematic.stage.Blade;
import dev.macronis.radahn.festival.cinematic.stage.Impact;
import dev.macronis.radahn.festival.cinematic.stage.ShardBurst;
import dev.macronis.radahn.festival.cinematic.stage.Stage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The champion: the greatsword plants itself in front of them as a trophy, a column of
 * light goes up around it, and their name floats over their head for a while.
 */
public final class Victory {

    private static final int FALL = 18;

    private final RadahnFestival plugin;

    public Victory(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /** Champion's thread. */
    public void play(Player champ) {
        crown(champ);
        Location at = champ.getLocation();
        Vector ahead = at.getDirection().setY(0);
        if (ahead.lengthSquared() < 0.01) ahead = new Vector(0, 0, 1);
        at.add(ahead.normalize().multiply(2.5));
        at.setPitch(0);
        at.setYaw(at.getYaw() + 90);

        Stage stage = plugin.stages().at(at, 140);
        Blade blade = new Blade(stage, 18f, 3.2f, FALL);
        var pal = stage.palette();
        stage.at(1, blade::drop);
        stage.at(1 + FALL, () -> {
            Impact.play(stage, 0.6);
            ShardBurst.launch(stage, 16, 0.3, 50);
            blade.settle(90);
            stage.world().playSound(stage.anchor(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            stage.world().playSound(stage.anchor(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.7f);
        });
        // a column of light winding up around the blade
        stage.every(age -> {
            if (age < FALL) return true;
            int t = age - FALL;
            Location base = stage.anchor();
            for (int s = 0; s < 3; s++) {
                double a = t * 0.3 + s * Math.PI * 2 / 3;
                double y = (t % 30) * 0.18;
                stage.world().spawnParticle(Particle.DUST, base.getX() + Math.cos(a) * 1.1, base.getY() + y, base.getZ() + Math.sin(a) * 1.1,
                        1, 0, 0, 0, 0, pal.dustAlong(y / 5.4, 1.3f));
            }
            if (t % 4 == 0) stage.world().spawnParticle(Particle.END_ROD, base.clone().add(0, 0.5, 0), 3, 0.2, 2, 0.2, 0.02);
            return t < 90;
        });
        stage.start();
    }

    /** The name rides on the champion, so it's spawned and removed on their thread and the label's own. */
    private void crown(Player champ) {
        var text = plugin.messages().get("cinematic.label-champion", Placeholder.unparsed("player", champ.getName()));
        TextDisplay label = champ.getWorld().spawn(champ.getLocation(), TextDisplay.class, d -> {
            plugin.stages().own(d);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setShadowed(true);
            d.setDefaultBackground(false);
            d.setBackgroundColor(Color.fromARGB(0x40, 0x0B, 0x10, 0x2A));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(0, 0.55f, 0), new Quaternionf(), new Vector3f(1.2f), new Quaternionf()));
        });
        champ.addPassenger(label);
        champ.playSound(champ, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.2f);
        plugin.tasks().entityLater(label, 200, () -> plugin.stages().remove(label));
    }
}
