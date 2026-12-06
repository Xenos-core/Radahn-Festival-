package dev.macronis.radahn.festival;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Zone;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * Keeps outsiders out of a running fight, and makes barriers and the arena's sturdy blocks
 * unbreakable and pearl proof while it runs.
 */
public final class GuardListener implements Listener {

    private static final String BYPASS = "radahn.admin";

    private final RadahnFestival plugin;
    private final Sessions sessions;
    private final FestivalService festivals;

    public GuardListener(RadahnFestival plugin, Sessions sessions, FestivalService festivals) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.festivals = festivals;
    }

    /** The arena of the festival that's in progress, null when nobody is in an arena. */
    private Arena live() {
        Festival f = festivals.current();
        return f != null && f.phase().inArena() ? f.arena() : null;
    }

    private boolean outsider(Player p) {
        return !sessions.in(p) && !p.hasPermission(BYPASS);
    }

    private static long key(Block b) {
        return ((long) b.getX() & 0x3FFFFFF) << 38 | ((long) b.getZ() & 0x3FFFFFF) << 12 | (b.getY() & 0xFFF);
    }

    private static boolean sturdy(Arena arena, Block b) {
        return arena.isSturdy(b.getType(), key(b)) && inside(arena.zone(), b);
    }

    private static boolean inside(Zone z, Block b) {
        return z != null && b.getWorld().getName().equals(z.world()) && z.containsBlock(b.getX(), b.getY(), b.getZ());
    }

    // --- outsiders stay out of the pit --------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Arena arena = live();
        if (arena == null) return;
        Zone pit = arena.noLeave();
        Player p = event.getPlayer();
        if (pit == null || !pit.contains(event.getTo()) || !outsider(p)) return;

        if (!pit.contains(event.getFrom())) {
            event.setTo(event.getFrom());
            Vector out = event.getFrom().toVector().subtract(pit.center()).setY(0);
            if (out.lengthSquared() > 0.01) p.setVelocity(out.normalize().multiply(0.6).setY(0.25));
            p.playSound(p, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 0.6f, 1.4f);
            plugin.messages().send(p, "festival.keep-out");
            return;
        }
        // already inside (logged in there, got left behind): out they go
        Location spawn = p.getWorld().getSpawnLocation();
        p.teleportAsync(spawn, PlayerTeleportEvent.TeleportCause.PLUGIN);
        plugin.messages().send(p, "festival.keep-out");
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Arena arena = live();
        if (arena == null) return;
        Zone pit = arena.noLeave();
        Player p = event.getPlayer();
        if (pit != null && pit.contains(event.getTo()) && !pit.contains(event.getFrom()) && outsider(p)) {
            event.setCancelled(true);
            plugin.messages().send(p, "festival.keep-out");
            return;
        }
        // a pearl can't drop anyone inside a sturdy block
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL && intoSturdy(arena, event.getTo())) {
            event.setCancelled(true);
        }
    }

    private boolean intoSturdy(Arena arena, Location to) {
        Zone zone = arena.zone();
        if (zone == null || !zone.contains(to) || !Bukkit.isOwnedByCurrentRegion(to)) return false;
        Block feet = to.getBlock();
        return sturdy(arena, feet) || sturdy(arena, feet.getRelative(0, 1, 0));
    }

    /** Nobody outside the fight hurts a fighter, arrows and pearls from the outside included. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !sessions.is(victim, Role.FIGHTER)) return;
        Entity damager = event.getDamager();
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) damager = shooter;
        if (damager instanceof Player attacker && !sessions.is(attacker, Role.FIGHTER)) event.setCancelled(true);
    }

    // --- sturdy blocks ------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Arena arena = live();
        if (arena == null || !sturdy(arena, event.getBlock())) return;
        if (!sessions.in(event.getPlayer()) && event.getPlayer().hasPermission(BYPASS)) return;
        event.setCancelled(true);
    }

    /** Whatever gets placed mid-festival stays breakable, even if it's a sturdy type. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Arena arena = live();
        Block b = event.getBlock();
        if (arena != null && arena.isSturdy(b.getType()) && inside(arena.zone(), b)) arena.placed().add(key(b));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        spare(event.blockList());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        spare(event.blockList());
    }

    private void spare(List<Block> blocks) {
        Arena arena = live();
        if (arena == null) return;
        blocks.removeIf(b -> sturdy(arena, b));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent event) {
        if (moves(event.getBlocks())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent event) {
        if (moves(event.getBlocks())) event.setCancelled(true);
    }

    private boolean moves(List<Block> blocks) {
        Arena arena = live();
        if (arena == null) return false;
        for (Block b : blocks) if (sturdy(arena, b)) return true;
        return false;
    }

    /** Pearls bounce off barriers and sturdy blocks instead of landing on or in them. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPearlHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof EnderPearl pearl)) return;
        Block hit = event.getHitBlock();
        if (hit == null || event.getHitBlockFace() == null) return;
        Arena arena = live();
        if (arena == null || !sturdy(arena, hit)) return;

        event.setCancelled(true);
        BlockFace face = event.getHitBlockFace();
        Vector n = face.getDirection();
        Vector v = pearl.getVelocity();
        double dot = v.dot(n);
        if (dot < 0) v.subtract(n.clone().multiply(2 * dot));
        else v.add(n.clone().multiply(0.3)); // grazing hit, just push it off the face
        v.multiply(0.85);

        Location at = pearl.getLocation();
        // out of bounce on a sturdy floor, it would hop there forever
        if (v.lengthSquared() < 0.01 || face == BlockFace.UP && Math.abs(v.getY()) < 0.1) {
            pearl.remove();
            at.getWorld().spawnParticle(Particle.END_ROD, at, 8, 0.1, 0.1, 0.1, 0.05);
            return;
        }
        pearl.setVelocity(v);

        at.getWorld().spawnParticle(Particle.END_ROD, at, 8, 0.1, 0.1, 0.1, 0.05);
        at.getWorld().spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 6, 0.15, 0.15, 0.15, 0, plugin.messages().palette().fade(1f));
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.6f);
    }
}
