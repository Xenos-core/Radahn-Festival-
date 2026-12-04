package dev.macronis.radahn.festival.cinematic.stage;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A floating name over a cinematic, always facing the viewer, drifting and breathing. */
public final class Label {

    private static final int EVERY = 3;

    private final Stage stage;
    private final float height;
    private final float scale;
    private TextDisplay display;
    private boolean still;

    public Label(Stage stage, float height, float scale) {
        this.stage = stage;
        this.height = height;
        this.scale = scale;
    }

    public void show(Component text) {
        display = stage.spawn(TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setShadowed(true);
            d.setDefaultBackground(false);
            d.setBackgroundColor(Color.fromARGB(0x40, 0x0B, 0x10, 0x2A));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setLineWidth(300);
            d.setViewRange(2f);
            Displays.pose(d, new Vector3f(0, height - 0.6f, 0), new Quaternionf(), 0.01f, 0);
        });
        // pop in, then breathe
        stage.after(1, () -> {
            if (display.isValid()) Displays.pose(display, new Vector3f(0, height, 0), new Quaternionf(), scale, 6);
        });
        stage.every(this::tick);
    }

    /** Freeze it in place, the way people stop breathing when something hits. */
    public void hold() {
        still = true;
    }

    public void hide(int ticks) {
        still = true;
        if (display != null && display.isValid()) {
            Displays.pose(display, new Vector3f(0, height + 0.5f, 0), new Quaternionf(), 0.01f, ticks);
        }
    }

    private boolean tick(int age) {
        if (display == null || !display.isValid()) return false;
        if (still || age < 8 || age % EVERY != 0) return true;
        double phase = age / 40.0 * Math.PI * 2;
        float y = height + (float) (Math.sin(phase) * 0.08);
        float s = scale * (1 + (float) Math.sin(phase * 2) * 0.03f);
        Displays.pose(display, new Vector3f(0, y, 0), new Quaternionf(), s, EVERY);
        return true;
    }
}
