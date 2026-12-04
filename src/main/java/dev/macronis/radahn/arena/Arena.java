package dev.macronis.radahn.arena;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One festival ground. Setup changes are rare and reads are constant during a fight,
 * so the lists are copy-on-write and the boxes are swapped whole.
 */
public final class Arena {

    public enum Status { READY, IN_USE, RESETTING }

    private final String name;
    private volatile Cuboid zone;
    private volatile Cuboid noLeave;
    private final List<Spot> spawns = new CopyOnWriteArrayList<>();
    private final List<Spot> seats = new CopyOnWriteArrayList<>();
    private volatile Status status = Status.READY;

    public Arena(String name) {
        this.name = name;
    }

    public String name() { return name; }
    public Cuboid zone() { return zone; }
    public Cuboid noLeave() { return noLeave; }
    public List<Spot> spawns() { return spawns; }
    public List<Spot> seats() { return seats; }
    public Status status() { return status; }

    public void zone(Cuboid zone) { this.zone = zone; }
    public void noLeave(Cuboid noLeave) { this.noLeave = noLeave; }
    public void status(Status status) { this.status = status; }

    public String world() {
        return zone == null ? null : zone.world();
    }

    /** What's still missing before this arena can host a festival, empty if nothing. */
    public List<String> problems(int minPlayers) {
        var out = new ArrayList<String>();
        if (zone == null) out.add("no arena zone");
        if (noLeave == null) out.add("no NoLeaveZone");
        if (zone != null && noLeave != null && !zone.encloses(noLeave)) out.add("NoLeaveZone sticks out of the arena zone");
        if (spawns.size() < minPlayers) out.add("needs at least " + minPlayers + " entry points (has " + spawns.size() + ")");
        if (seats.isEmpty()) out.add("no spectator seats");
        return out;
    }

    public boolean playable(int minPlayers) {
        return problems(minPlayers).isEmpty();
    }
}
