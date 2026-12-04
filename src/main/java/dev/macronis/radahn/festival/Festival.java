package dev.macronis.radahn.festival;

import dev.macronis.radahn.arena.Arena;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * State of the one festival that's running. Only the global region thread changes
 * the phase; the sets are synchronized because joins and deaths come in from player threads.
 */
public final class Festival {

    private final Arena arena;
    private volatile Phase phase = Phase.QUEUE;
    private volatile int secondsLeft;

    // queue order = sign-up order, which is also the order the names get "written in" later
    private final Set<UUID> queue = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Set<UUID> alive = Collections.synchronizedSet(new LinkedHashSet<>());
    private final List<UUID> fallen = Collections.synchronizedList(new ArrayList<>());
    private final Map<UUID, Integer> kills = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();

    Festival(Arena arena, int queueSeconds) {
        this.arena = arena;
        this.secondsLeft = queueSeconds;
    }

    public Arena arena() { return arena; }
    public Phase phase() { return phase; }
    public int secondsLeft() { return secondsLeft; }

    void phase(Phase phase) { this.phase = phase; }
    void secondsLeft(int s) { this.secondsLeft = s; }
    int tickDown() { return --secondsLeft; }

    public Set<UUID> queue() { return queue; }
    public Set<UUID> alive() { return alive; }
    public boolean isAlive(UUID uuid) { return alive.contains(uuid); }

    /** Eliminated players, first out first. */
    public List<UUID> fallen() { return fallen; }

    public int kills(UUID uuid) { return kills.getOrDefault(uuid, 0); }
    void addKill(UUID uuid) { kills.merge(uuid, 1, Integer::sum); }

    public String name(UUID uuid) { return names.getOrDefault(uuid, "?"); }
    void remember(UUID uuid, String name) { names.put(uuid, name); }

    /**
     * 1st = winner (or null), 2nd = last one to fall, 3rd = the one before.
     * Returns up to three entries, in place order.
     */
    public List<UUID> podium(UUID winner) {
        var out = new ArrayList<UUID>(3);
        if (winner != null) out.add(winner);
        synchronized (fallen) {
            for (int i = fallen.size() - 1; i >= 0 && out.size() < 3; i--) out.add(fallen.get(i));
        }
        return out;
    }
}
