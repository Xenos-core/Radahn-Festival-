package dev.macronis.radahn.session;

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
        Player player = event.getPlayer();
        plugin.stashes().load(player.getUniqueId()).thenAccept(found -> found.ifPresent(stash ->
                plugin.tasks().entity(player, () -> {
                    if (plugin.sessions().in(player)) return;
                    stash.apply(player);
                    player.teleportAsync(stash.origin(), PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> {
                        if (ok) plugin.stashes().discard(player.getUniqueId());
                    });
                    plugin.messages().send(player, "watch.recovered");
                })));
    }
}
