package dev.macronis.radahn.spectate;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Zone;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.util.Locale;

/**
 * Keeps the stands peaceful. Every handler bails on the first line for anyone
 * who isn't spectating, which is almost everyone almost all the time.
 */
public final class SpectatorListener implements Listener {

    private final RadahnFestival plugin;
    private final Sessions sessions;

    public SpectatorListener(RadahnFestival plugin, Sessions sessions) {
        this.plugin = plugin;
        this.sessions = sessions;
    }

    private boolean watching(Entity entity) {
        return entity instanceof Player p && sessions.is(p, Role.SPECTATOR);
    }

    private void block(Entity who, Cancellable event) {
        if (watching(who)) event.setCancelled(true);
    }

    // --- no harm in either direction --------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        block(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
            damager = shooter;
        }
        block(damager, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        block(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        if (event.getTarget() != null) block(event.getTarget(), event);
    }

    // --- hands off the world ----------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        block(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickupAttempt(PlayerAttemptPickupItemEvent event) {
        if (watching(event.getPlayer())) {
            event.setCancelled(true);
            event.setFlyAtPlayer(false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!watching(event.getPlayer())) return;
        // looking through the spyglass is the one thing they're here to do
        boolean spyglass = plugin.spectators().isSpyglass(event.getItem())
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK);
        event.setUseInteractedBlock(Event.Result.DENY);
        if (!spyglass) event.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickBlock(PlayerPickItemEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        block(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        block(event.getWhoClicked(), event);
    }

    // --- stay seated, stay quiet ------------------------------------------

    // --- the stands are a cage ----------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Sessions.Entry entry = sessions.get(event.getPlayer());
        if (entry == null || entry.role() != Role.SPECTATOR || entry.releasing()) return;

        Arena arena = entry.arena();
        Zone stands = arena.stands();
        if (stands == null || arena.inStands(event.getTo())) return;

        Player p = event.getPlayer();
        if (arena.inStands(event.getFrom())) {
            // walked into the edge: hold them on their side and nudge them back in,
            // away from the pit if that's the wall they hit, otherwise towards the middle of the stands
            Zone pit = arena.noLeave();
            boolean intoPit = pit != null && pit.contains(event.getTo());
            event.setTo(event.getFrom());
            Vector in = intoPit
                    ? event.getFrom().toVector().subtract(pit.center()).setY(0)
                    : stands.center().subtract(event.getFrom().toVector()).setY(0);
            if (in.lengthSquared() > 0.01) p.setVelocity(in.normalize().multiply(0.35).setY(0.15));
            p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.5f, 0.6f);
        } else {
            // outside and not coming from inside (fell, got pushed, lag) - put them back properly
            Location back = plugin.spectators().randomSpawn(entry.arena());
            if (back != null) {
                entry.releasing(true);
                p.teleportAsync(back, PlayerTeleportEvent.TeleportCause.PLUGIN)
                        .whenComplete((ok, err) -> entry.releasing(false));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Sessions.Entry entry = sessions.get(event.getPlayer());
        if (entry == null || entry.role() != Role.SPECTATOR || entry.releasing()) return;
        if (entry.arena().stands() != null && !entry.arena().inStands(event.getTo())) {
            // /tpa, /home, /spawn from other plugins - nope, /leave is the way out
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!watching(event.getPlayer())) return;
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);

        if (!plugin.settings().spectators().allowedCommands().contains(label)) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "watch.command-blocked");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        if (watching(event.getPlayer())) {
            plugin.spectators().quit(event.getPlayer());
        }
    }
}
