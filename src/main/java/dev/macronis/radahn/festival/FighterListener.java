package dev.macronis.radahn.festival;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rules for people inside the fight: the NoLeaveZone, pearls bouncing off it,
 * frozen until the countdown ends, commands locked, death and quitting.
 */
public final class FighterListener implements Listener {

    private final RadahnFestival plugin;
    private final Sessions sessions;
    private final FestivalService festivals;

    public FighterListener(RadahnFestival plugin, Sessions sessions, FestivalService festivals) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.festivals = festivals;
    }

    private Sessions.Entry fighter(Entity e) {
        if (!(e instanceof Player p)) return null;
        Sessions.Entry entry = sessions.get(p);
        return entry != null && entry.role() == Role.FIGHTER ? entry : null;
    }

    private Phase phase() {
        Festival f = festivals.current();
        return f == null ? Phase.IDLE : f.phase();
    }

    /** Before the blast nobody does anything. */
    private boolean frozen() {
        Phase p = phase();
        return p == Phase.GATHERING || p == Phase.COUNTDOWN;
    }

    // --- the NoLeaveZone --------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Sessions.Entry entry = fighter(event.getPlayer());
        if (entry == null || entry.releasing()) return;
        Location from = event.getFrom(), to = event.getTo();

        if (frozen()) {
            if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
                // keep the head free so they can look around, pin the body
                Location pinned = from.clone();
                pinned.setYaw(to.getYaw());
                pinned.setPitch(to.getPitch());
                event.setTo(pinned);
            }
            return;
        }

        if (!event.hasChangedBlock()) return;
        Cuboid pit = entry.arena().noLeave();
        if (pit == null || pit.contains(to)) return;

        Player p = event.getPlayer();
        if (pit.contains(from)) {
            event.setTo(from);
            bounce(p, pit, from);
        } else {
            Location back = plugin.spectators().randomSpawnIn(entry.arena().spawns());
            if (back != null) {
                entry.releasing(true);
                p.teleportAsync(back, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> entry.releasing(false));
            }
        }
    }

    private void bounce(Player p, Cuboid pit, Location from) {
        Vector in = pit.center().subtract(from.toVector()).setY(0);
        if (in.lengthSquared() > 0.01) p.setVelocity(in.normalize().multiply(0.6).setY(0.25));
        p.getWorld().spawnParticle(Particle.DUST, from.clone().add(0, 1, 0), 12, 0.3, 0.6, 0.3, 0,
                new Particle.DustOptions(Color.fromRGB(0xFF2A2A), 1.4f));
        p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.6f, 1.4f);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Sessions.Entry entry = fighter(event.getPlayer());
        if (entry == null || entry.releasing()) return;
        Cuboid pit = entry.arena().noLeave();
        // pearls, chorus, /tpa, /home... nothing lands outside the pit
        if (pit != null && !pit.contains(event.getTo())) event.setCancelled(true);
    }

    /** Fighter pearls bounce off the NoLeaveZone walls like a mirror. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        Projectile proj = event.getEntity();
        if (!(proj instanceof EnderPearl pearl) || !(proj.getShooter() instanceof Player shooter)) return;
        Sessions.Entry entry = fighter(shooter);
        if (entry == null) return;
        Cuboid pit = entry.arena().noLeave();
        if (pit == null) return;

        // entity task dies with the pearl, so nothing to clean up
        plugin.tasks().entityTimer(pearl, 1, 1, task -> mirror(pearl, pit));
    }

    private void mirror(EnderPearl pearl, Cuboid pit) {
        Location at = pearl.getLocation();
        Vector v = pearl.getVelocity();
        double nx = at.getX() + v.getX(), ny = at.getY() + v.getY(), nz = at.getZ() + v.getZ();

        boolean hit = false;
        if (nx < pit.minX() || nx > pit.maxX() + 1) { v.setX(-v.getX()); hit = true; }
        if (nz < pit.minZ() || nz > pit.maxZ() + 1) { v.setZ(-v.getZ()); hit = true; }
        if (ny > pit.maxY() + 1) { v.setY(-Math.abs(v.getY())); hit = true; }
        if (!hit) return;

        pearl.setVelocity(v.multiply(0.85));
        at.getWorld().spawnParticle(Particle.END_ROD, at, 8, 0.1, 0.1, 0.1, 0.05);
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.6f);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && fighter(event.getEntity()) != null && !plugin.settings().fighters().allowElytra()) {
            event.setCancelled(true);
        }
    }

    // --- frozen before the blast ------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (fighter(event.getEntity()) != null && frozen()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) damager = shooter;
        if (fighter(damager) == null) return;
        // no fighting before the start, no reaching out of the pit to hit outsiders
        if (frozen() || fighter(event.getEntity()) == null && event.getEntity() instanceof Player) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (fighter(event.getPlayer()) != null && frozen()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        block(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Sessions.Entry entry = fighter(event.getPlayer());
        if (entry == null) return;
        Cuboid pit = entry.arena().noLeave();
        if (frozen() || pit == null || !pit.containsBlock(event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Sessions.Entry entry = fighter(event.getPlayer());
        if (entry == null) return;
        Cuboid pit = entry.arena().noLeave();
        if (frozen() || pit == null || !pit.containsBlock(event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ())) {
            event.setCancelled(true);
        }
    }

    private void block(Player p, Cancellable event) {
        if (fighter(p) != null && frozen()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (fighter(event.getPlayer()) == null) return;
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);
        if (!plugin.settings().fighters().allowedCommands().contains(label)) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "festival.command-blocked");
        }
    }

    // --- death and quitting -----------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getPlayer();
        Sessions.Entry entry = fighter(victim);
        if (entry == null) return;

        // their gear stays on the arena floor for the others, nothing comes home with them
        event.setKeepInventory(false);
        event.setKeepLevel(false);
        event.deathMessage(null);

        Player killer = victim.getKiller();
        if (killer != null && fighter(killer) != null && !killer.equals(victim)) giveArmor(event, victim, killer);
        festivals.deaths().sword(victim.getLocation());
        festivals.eliminate(victim.getUniqueId(), killer == null ? null : killer.getUniqueId(),
                FestivalService.Cause.KILLED);
    }

    /** The victim's armor goes straight into the killer's inventory instead of the floor. */
    private void giveArmor(PlayerDeathEvent event, Player victim, Player killer) {
        List<ItemStack> armor = new ArrayList<>(4);
        for (ItemStack piece : victim.getInventory().getArmorContents()) {
            if (piece == null || piece.getType().isAir()) continue;
            var drops = event.getDrops().iterator();
            while (drops.hasNext()) {
                if (drops.next().isSimilar(piece)) {
                    drops.remove();
                    armor.add(piece.clone());
                    break;
                }
            }
        }
        if (armor.isEmpty()) return;
        plugin.tasks().entity(killer, () -> {
            var overflow = killer.getInventory().addItem(armor.toArray(ItemStack[]::new));
            overflow.values().forEach(item -> killer.getWorld().dropItemNaturally(killer.getLocation(), item));
            killer.playSound(killer, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.8f);
            plugin.messages().send(killer, "festival.armor-taken", Placeholder.unparsed("player", victim.getName()));
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Sessions.Entry entry = fighter(p);
        if (entry == null) return;
        Festival f = festivals.current();
        if (f != null && f.isAlive(p.getUniqueId())) return; // shouldn't happen, but don't eat a live fighter

        Location stands = plugin.spectators().randomSpawn(entry.arena());
        if (stands == null) {
            // no stands set up, straight home it is
            event.setRespawnLocation(entry.stash().origin());
            plugin.tasks().entityLater(p, 1, () -> festivals.sendHome(p));
            return;
        }
        event.setRespawnLocation(stands);
        plugin.tasks().entityLater(p, 1, () -> plugin.spectators().adopt(p, entry));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        festivals.quit(event.getPlayer());
    }
}
