package dev.macronis.radahn.session;

import dev.macronis.radahn.arena.Arena;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is currently part of a festival and as what. Every listener asks this first,
 * so for the 180+ players who aren't involved an event costs one map lookup.
 */
public final class Sessions {

    public static final class Entry {
        private final UUID uuid;
        private final Arena arena;
        private volatile Role role;
        private volatile PlayerStash stash;
        private volatile Entity seat;
        private volatile int seatIndex = -1;
        /** Set while we move them ourselves, so our own listeners don't fight us. */
        private volatile boolean releasing;

        Entry(UUID uuid, Arena arena, Role role, PlayerStash stash) {
            this.uuid = uuid;
            this.arena = arena;
            this.role = role;
            this.stash = stash;
        }

        public UUID uuid() { return uuid; }
        public Arena arena() { return arena; }
        public Role role() { return role; }
        public PlayerStash stash() { return stash; }
        public Entity seat() { return seat; }
        public int seatIndex() { return seatIndex; }
        public boolean releasing() { return releasing; }

        public void role(Role role) { this.role = role; }
        public void stash(PlayerStash stash) { this.stash = stash; }
        public void seat(Entity seat, int index) { this.seat = seat; this.seatIndex = index; }
        public void releasing(boolean releasing) { this.releasing = releasing; }
    }

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    public Entry get(UUID uuid) {
        return entries.get(uuid);
    }

    public Entry get(Player player) {
        return entries.get(player.getUniqueId());
    }

    public boolean in(Player player) {
        return entries.containsKey(player.getUniqueId());
    }

    public boolean is(Player player, Role role) {
        Entry e = entries.get(player.getUniqueId());
        return e != null && e.role == role;
    }

    /** Adds them, or returns null if they're already in something. */
    public Entry join(Player player, Arena arena, Role role, PlayerStash stash) {
        var entry = new Entry(player.getUniqueId(), arena, role, stash);
        return entries.putIfAbsent(player.getUniqueId(), entry) == null ? entry : null;
    }

    public Entry remove(UUID uuid) {
        return entries.remove(uuid);
    }

    public Collection<Entry> all() {
        return entries.values();
    }
}
