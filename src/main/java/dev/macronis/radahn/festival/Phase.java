package dev.macronis.radahn.festival;

public enum Phase {
    /** Nothing running. */
    IDLE,
    /** Announced, people are signing up. */
    QUEUE,
    /** Pulling everyone in and locking them in place. */
    GATHERING,
    /** Everyone's in, counting down. Nobody moves. */
    COUNTDOWN,
    FIGHTING,
    /** One left, they get a minute to loot. */
    LOOTING,
    /** Sending everyone home and cleaning up. */
    ENDING;

    public boolean inArena() {
        return this == GATHERING || this == COUNTDOWN || this == FIGHTING || this == LOOTING;
    }
}
