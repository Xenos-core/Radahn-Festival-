package dev.macronis.radahn.profile;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A player's festival data while they're online. Fields are atomic because a profile
 * gets poked from the player's own region thread, the global thread (festival logic)
 * and the io pool (saving) - no locks needed for simple counters.
 */
public final class FestivalProfile {

    private final UUID uuid;
    private volatile String name;

    private final AtomicInteger keys;
    private final AtomicInteger wins;
    private final AtomicInteger kills;
    private final AtomicInteger deaths;
    private final AtomicInteger played;

    private volatile boolean banned;
    private volatile String banReason;

    private final AtomicBoolean dirty = new AtomicBoolean();

    public FestivalProfile(UUID uuid, String name, int keys, int wins, int kills, int deaths,
                           int played, boolean banned, String banReason) {
        this.uuid = uuid;
        this.name = name;
        this.keys = new AtomicInteger(keys);
        this.wins = new AtomicInteger(wins);
        this.kills = new AtomicInteger(kills);
        this.deaths = new AtomicInteger(deaths);
        this.played = new AtomicInteger(played);
        this.banned = banned;
        this.banReason = banReason;
    }

    public UUID uuid() { return uuid; }
    public String name() { return name; }
    public int keys() { return keys.get(); }
    public int wins() { return wins.get(); }
    public int kills() { return kills.get(); }
    public int deaths() { return deaths.get(); }
    public int played() { return played.get(); }
    public boolean banned() { return banned; }
    public String banReason() { return banReason; }

    public void name(String name) {
        if (!name.equals(this.name)) {
            this.name = name;
            touch();
        }
    }

    /** Takes {@code amount} keys if the player has them. All or nothing. */
    public boolean takeKeys(int amount) {
        while (true) {
            int have = keys.get();
            if (have < amount) return false;
            if (keys.compareAndSet(have, have - amount)) {
                touch();
                return true;
            }
        }
    }

    public int addKeys(int amount) {
        touch();
        return keys.updateAndGet(k -> (int) Math.clamp((long) k + amount, 0, Integer.MAX_VALUE));
    }

    public void setKeys(int amount) {
        keys.set(Math.max(0, amount));
        touch();
    }

    public void addWin() { wins.incrementAndGet(); touch(); }
    public void addKill() { kills.incrementAndGet(); touch(); }
    public void addDeath() { deaths.incrementAndGet(); touch(); }
    public void addPlayed() { played.incrementAndGet(); touch(); }

    public void ban(String reason) {
        banned = true;
        banReason = reason;
        touch();
    }

    public void unban() {
        banned = false;
        banReason = null;
        touch();
    }

    private void touch() {
        dirty.set(true);
    }

    /** Clears the dirty flag and tells you whether there was anything to save. */
    boolean consumeDirty() {
        return dirty.getAndSet(false);
    }

    void markDirty() {
        dirty.set(true);
    }
}
