package dev.macronis.radahn.arena;

import org.bukkit.Location;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One festival ground. Setup changes are rare and reads are constant during a fight,
 * so the lists are copy-on-write and the boxes are swapped whole.
 */
public final class Arena {

    public enum Status { READY, IN_USE, RESETTING }

    private final String name;
    private volatile String world;
    private volatile Zone zone;
    private volatile Zone noLeave;
    private volatile Zone stands;
    private final List<Spot> spawns = new CopyOnWriteArrayList<>();
    private final List<Spot> standSpawns = new CopyOnWriteArrayList<>();
    // block types nobody can break or pearl through while a festival runs here
    private final Set<Material> sturdy = ConcurrentHashMap.newKeySet();
    // block keys placed during the current festival, those never count as sturdy
    private final Set<Long> placed = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicReference<Status> status = new java.util.concurrent.atomic.AtomicReference<>(Status.READY);
    private volatile boolean snapshotted;
    // set while a fight is on, so a crash mid-festival still gets the arena cleaned on next boot
    private volatile boolean dirty;

    public Arena(String name, String world) {
        this.name = name;
        this.world = world;
    }

    public String name() { return name; }
    public Zone zone() { return zone; }
    public Zone noLeave() { return noLeave; }
    public List<Spot> spawns() { return spawns; }
    public Zone stands() { return stands; }
    public List<Spot> standSpawns() { return standSpawns; }
    public Set<Material> sturdy() { return sturdy; }
    public Set<Long> placed() { return placed; }

    /** Barriers always count, plus whatever was added with /radahn arena block. */
    public boolean isSturdy(Material type) {
        return type == Material.BARRIER || sturdy.contains(type);
    }

    /** A sturdy type that was part of the arena, not something a fighter put down. */
    public boolean isSturdy(Material type, long blockKey) {
        return isSturdy(type) && !placed.contains(blockKey);
    }
    public Status status() { return status.get(); }
    public boolean snapshotted() { return snapshotted; }
    public boolean dirty() { return dirty; }

    public void zone(Zone zone) {
        this.zone = zone;
        if (zone != null) this.world = zone.world();
    }
    public void noLeave(Zone noLeave) { this.noLeave = noLeave; }
    public void stands(Zone stands) { this.stands = stands; }
    public void status(Status status) { this.status.set(status); }
    /** Moves status only if it's still {@code from}. */
    public boolean claim(Status from, Status to) { return status.compareAndSet(from, to); }
    public void snapshotted(boolean snapshotted) { this.snapshotted = snapshotted; }
    public void dirty(boolean dirty) { this.dirty = dirty; }

    public String world() {
        return world;
    }

    /**
     * The stands minus the pit. That way the stands can be a big circle or box around the
     * NoLeaveZone and spectators still can't step into the fight.
     */
    public boolean inStands(Location loc) {
        Zone s = stands, pit = noLeave;
        return s != null && s.contains(loc) && (pit == null || !pit.contains(loc));
    }

    /** One of the three areas by its setup name: zone, noleave or stands. */
    public Zone part(String part) {
        return switch (part) {
            case "zone" -> zone;
            case "noleave" -> noLeave;
            case "stands" -> stands;
            default -> throw new IllegalArgumentException(part);
        };
    }

    public void part(String part, Zone z) {
        switch (part) {
            case "zone" -> zone(z);
            case "noleave" -> noLeave(z);
            case "stands" -> stands(z);
            default -> throw new IllegalArgumentException(part);
        }
    }

    /** What's still missing before this arena can host a festival, empty if nothing. */
    public List<String> problems(int minPlayers) {
        var out = new ArrayList<String>();
        if (zone == null) out.add("no arena zone");
        if (noLeave == null) out.add("no NoLeaveZone");
        if (zone != null && noLeave != null && !zone.encloses(noLeave)) out.add("NoLeaveZone sticks out of the arena zone");
        if (spawns.size() < minPlayers) out.add("needs at least " + minPlayers + " entry points (has " + spawns.size() + ")");
        if (noLeave != null && spawns.stream().anyMatch(s -> !noLeave.contains(s.x(), s.y(), s.z()))) out.add("an entry point is outside the NoLeaveZone");
        if (stands == null) out.add("no spectator stands");
        if (zone != null && stands != null && !zone.encloses(stands)) out.add("stands stick out of the arena zone");
        if (stands != null && noLeave != null && noLeave.encloses(stands)) out.add("the stands sit inside the NoLeaveZone");
        if (noLeave != null && standSpawns.stream().anyMatch(s -> noLeave.contains(s.x(), s.y(), s.z()))) out.add("a stand spawn is inside the NoLeaveZone");
        if (stands != null && standSpawns.stream().anyMatch(s -> !stands.contains(s.x(), s.y(), s.z()))) out.add("a stand spawn is outside the stands");
        if (standSpawns.isEmpty()) out.add("no spectator spawn points");
        if (!snapshotted) out.add("no clean snapshot yet (/radahn arena snapshot " + name + ")");
        return out;
    }

    public boolean playable(int minPlayers) {
        return problems(minPlayers).isEmpty();
    }
}
