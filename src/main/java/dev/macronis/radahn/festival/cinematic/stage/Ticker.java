package dev.macronis.radahn.festival.cinematic.stage;

/** Runs every tick on the stage's region thread. {@code age} starts at 1; return false when done. */
@FunctionalInterface
public interface Ticker {
    boolean tick(int age);
}
