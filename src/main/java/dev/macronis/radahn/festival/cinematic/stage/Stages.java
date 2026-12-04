package dev.macronis.radahn.festival.cinematic.stage;

import dev.macronis.radahn.RadahnFestival;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns every running stage and every entity they spawn. Spawned entities carry a tag and are
 * never saved, and anything tagged that turns up in a loading chunk without a live stage
 * (crash, hard stop) is removed on the spot, on the thread that owns that chunk.
 */
public final class Stages implements Listener {

    private final RadahnFestival plugin;
    private final NamespacedKey tag;
    private final Set<UUID> live = ConcurrentHashMap.newKeySet();
    private final Set<Stage> running = ConcurrentHashMap.newKeySet();

    public Stages(RadahnFestival plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "fx");
    }

    /** A new cinematic anchored at {@code at}. Call {@link Stage#start()} once its cues are set. */
    public Stage at(Location at, int hardLimitTicks) {
        return new Stage(plugin, this, at, hardLimitTicks);
    }

    /** Tags an entity spawned outside a stage (chains, labels riding players) so leftovers still get cleaned. */
    public void own(Entity e) {
        e.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        e.setPersistent(false);
        live.add(e.getUniqueId());
    }

    public boolean owns(Entity e) {
        return e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE);
    }

    public void release(Entity e) {
        live.remove(e.getUniqueId());
    }

    /** Removes an owned entity on whichever thread owns it now. */
    public void remove(Entity e) {
        release(e);
        if (plugin.getServer().isOwnedByCurrentRegion(e)) e.remove();
        else plugin.tasks().entity(e, e::remove);
    }

    public int running() {
        return running.size();
    }

    void started(Stage s) {
        running.add(s);
    }

    void ended(Stage s) {
        running.remove(s);
    }

    public void shutdown() {
        for (Stage s : Set.copyOf(running)) s.shutdown();
        running.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE) && !live.contains(e.getUniqueId())) {
                e.remove();
            }
        }
    }
}
