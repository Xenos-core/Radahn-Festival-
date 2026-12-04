package dev.macronis.radahn.festival.cinematic.stage;

import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Display entities never move, only their transformation does, so the client smooths it for free. */
public final class Displays {

    private Displays() {
    }

    public static void pose(Display d, Vector3f at, Quaternionf rot, float scale, int ticks) {
        pose(d, at, rot, new Vector3f(scale), ticks);
    }

    public static void pose(Display d, Vector3f at, Quaternionf rot, Vector3f scale, int ticks) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(Math.max(0, ticks));
        d.setTransformation(new Transformation(new Vector3f(at), new Quaternionf(rot), new Vector3f(scale), new Quaternionf()));
    }

    /** Slow start, hard finish: things falling from the sky. */
    public static double easeIn(double t) {
        double c = clamp(t);
        return 0.1 * c + 0.9 * c * c * c;
    }

    /** Fast start, soft landing: things rising or settling. */
    public static double easeOut(double t) {
        double c = 1 - clamp(t);
        return 1 - c * c * c;
    }

    static double clamp(double t) {
        return Math.max(0, Math.min(1, t));
    }
}
