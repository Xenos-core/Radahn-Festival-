package dev.macronis.radahn.session;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import dev.macronis.radahn.RadahnFestival;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Anyone who logs in with a stash file still on disk didn't make it home last time
 * (quit mid-festival, server crash, whatever). Put them back.
 */
public final class Recovery implements Listener {

    private final RadahnFestival plugin;

    public Recovery(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        restore(event.getPlayer());
    }

    /** Covers people who were still on the death screen when the festival ended. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerPostRespawnEvent event) {
        Player player = event.getPlayer();
        if (!plugin.sessions().in(player)) restore(player);
    }

    private void restore(Player player) {
        plugin.stashes().load(player.getUniqueId()).thenAccept(found -> found.ifPresent(stash ->
                plugin.tasks().entity(player, () -> {
                    if (plugin.sessions().in(player)) return;
                    player.teleportAsync(stash.origin(), PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> {
                        if (!ok) return;
                        // only once they're really back, otherwise the file stays for next time
                        plugin.tasks().entity(player, () -> {
                            if (plugin.sessions().in(player)) return;
                            stash.apply(player);
                            plugin.stashes().discard(player.getUniqueId());
                            plugin.messages().send(player, "watch.recovered");
                        });
                    });
                })));
    }
}
