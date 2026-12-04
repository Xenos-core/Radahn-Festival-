package dev.macronis.radahn.festival.cinematic.stage;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Radahn's greatsword coming down as a meteor of light: point first, turning slowly,
 * a comet tail behind it. It lands, sinks in, and breaks into light.
 */
public final class Blade {

    // the FIXED item model points up-right, this turns the tip straight down
    private static final float TIP_DOWN = (float) Math.toRadians(135);

    private final Stage stage;
    private final float height;
    private final float scale;
    private final int fall;
    private ItemDisplay display;
    private float turn;

    public Blade(Stage stage, float height, float scale, int fallTicks) {
        this.stage = stage;
        this.height = height;
        this.scale = scale;
        this.fall = fallTicks;
    }

    public void drop() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.editMeta(m -> m.setEnchantmentGlintOverride(true));
        var pal = stage.palette();
        display = stage.spawn(ItemDisplay.class, d -> {
            d.setItemStack(sword);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setGlowColorOverride(pal.bukkit(pal.primary()));
            d.setViewRange(3f);
            d.setShadowRadius(1.2f);
            d.setShadowStrength(0.6f);
            Displays.pose(d, new Vector3f(0, height, 0), rot(0), scale, 0);
        });
        stage.world().playSound(stage.anchor(), org.bukkit.Sound.ITEM_TRIDENT_RIPTIDE_3, 1.4f, 0.6f);
        stage.world().playSound(stage.anchor(), org.bukkit.Sound.BLOCK_BEACON_POWER_SELECT, 1.2f, 0.5f);
        stage.every(this::falling);
    }

    private boolean falling(int age) {
        if (display == null || !display.isValid()) return false;
        double t = Math.min(1.0, age / (double) fall);
        float y = (float) (landed() + (height - landed()) * (1 - Displays.easeIn(t)));
        turn = (float) (Math.PI * 1.5 * (1 - t));
        Displays.pose(display, new Vector3f(0, y, 0), rot(turn), scale, 1);

        Location tail = stage.anchor().add(0, y + scale * 0.9, 0);
        var pal = stage.palette();
        stage.world().spawnParticle(Particle.END_ROD, tail, 3, 0.15, 0.6, 0.15, 0.01);
        stage.world().spawnParticle(Particle.DUST_COLOR_TRANSITION, tail, 6, 0.25, 0.8, 0.25, 0, pal.fade(1.6f));
        if (age % 3 == 0) stage.world().spawnParticle(Particle.SOUL_FIRE_FLAME, tail, 2, 0.1, 0.4, 0.1, 0.01);
        return age < fall;
    }

    /** Sinks into the ground, then breaks apart just before {@code ticksLeft} runs out. */
    public void settle(int ticksLeft) {
        if (display == null || !display.isValid()) return;
        Displays.pose(display, new Vector3f(0, landed() - 0.5f, 0), rot(0), scale, 3);
        int shrink = Math.min(8, Math.max(2, ticksLeft / 3));
        stage.after(Math.max(1, ticksLeft - shrink), () -> {
            if (!display.isValid()) return;
            Displays.pose(display, new Vector3f(0, landed() - 0.2f, 0), rot(0.6f), 0.01f, shrink);
            stage.world().spawnParticle(Particle.END_ROD, stage.anchor().add(0, scale * 0.6, 0), 30, 0.2, scale * 0.4, 0.2, 0.06);
            stage.world().playSound(stage.anchor(), org.bukkit.Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.7f);
        });
    }

    // the blade's middle sits at its translation, so it lands with the tip just under the floor
    private float landed() {
        return scale * 0.45f;
    }

    private static Quaternionf rot(float yaw) {
        return new Quaternionf().rotateY(yaw).rotateZ(TIP_DOWN);
    }
}
