package dev.macronis.radahn.spectate;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.session.PlayerStash;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.util.BitSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The stands. Spectators aren't in spectator mode - they get a seat, a spyglass and
 * total peace (see {@link SpectatorListener}) until they /leave.
 */
public final class SpectatorService {

    public enum WatchResult { OK, ALREADY_IN, NO_SEATS, BANNED }

    // how far below the marked spot the seat entity sits, so the player looks seated on the block
    private static final double SEAT_DROP = 0.45;

    private final RadahnFestival plugin;
    private final Sessions sessions;
    private final NamespacedKey seatKey;
    private final NamespacedKey spyglassKey;
    private final Map<String, BitSet> takenSeats = new ConcurrentHashMap<>();

    public SpectatorService(RadahnFestival plugin, Sessions sessions) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.seatKey = new NamespacedKey(plugin, "seat");
        this.spyglassKey = new NamespacedKey(plugin, "spyglass");
    }

    /** Call on the player's thread. */
    public WatchResult watch(Player player, Arena arena) {
        if (arena.seats().isEmpty()) return WatchResult.NO_SEATS;
        var profile = plugin.profiles().get(player);
        if (profile != null && profile.banned()) return WatchResult.BANNED;

        PlayerStash stash = PlayerStash.capture(player, true);
        Sessions.Entry entry = sessions.join(player, arena, Role.SPECTATOR, stash);
        if (entry == null) return WatchResult.ALREADY_IN;

        // disk copy first - if anything below blows up their stuff is safe
        plugin.stashes().save(player.getUniqueId(), stash);

        int seatIndex = claimSeat(arena);
        Spot seat = arena.seats().get(seatIndex);
        Location target = seat.toLocation();
        if (target == null) {
            // seat's world isn't loaded, undo everything
            sessions.remove(player.getUniqueId());
            freeSeat(arena, seatIndex);
            plugin.stashes().discard(player.getUniqueId());
            return WatchResult.NO_SEATS;
        }

        prepare(player);
        entry.releasing(true);
        player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok ->
                plugin.tasks().entity(player, () -> {
                    entry.releasing(false);
                    if (ok) sit(player, entry, target, seatIndex);
                }));
        return WatchResult.OK;
    }

    /**
     * Gives back everything and sends them home. Player thread only.
     * Also used for eliminated fighters later on, they become spectators first.
     */
    public void leave(Player player) {
        Sessions.Entry entry = sessions.remove(player.getUniqueId());
        if (entry == null) return;

        entry.releasing(true);
        standUp(player, entry);

        PlayerStash stash = entry.stash();
        if (stash == null) return;

        clean(player);
        stash.apply(player);
        player.teleportAsync(stash.origin(), PlayerTeleportEvent.TeleportCause.PLUGIN).thenAccept(ok -> {
            if (ok) plugin.stashes().discard(player.getUniqueId());
        });
        plugin.messages().send(player, "watch.left");
    }

    /**
     * They logged out in the stands. Put their gear back right away so the server saves
     * them with it, the trip home happens on next login from the stash file.
     */
    public void quit(Player player) {
        Sessions.Entry entry = sessions.remove(player.getUniqueId());
        if (entry == null) return;
        entry.releasing(true);
        standUp(player, entry);
        clean(player);
        if (entry.stash() != null) entry.stash().apply(player);
    }

    public boolean isSpyglass(ItemStack item) {
        return item != null && item.getType() == Material.SPYGLASS
                && item.getPersistentDataContainer().has(spyglassKey);
    }

    public boolean isSeat(Entity entity) {
        return entity.getPersistentDataContainer().has(seatKey);
    }

    // --- internals ---------------------------------------------------------

    private void prepare(Player player) {
        clean(player);
        player.getInventory().clear();
        player.getInventory().setItem(0, spyglass());
        player.getInventory().setHeldItemSlot(0);
        player.setGameMode(GameMode.ADVENTURE);
        player.setAllowFlight(false);
        player.setFlying(false);
        player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.setFireTicks(0);
    }

    private void clean(Player player) {
        player.closeInventory();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFireTicks(0);
        player.setFallDistance(0);
    }

    private void sit(Player player, Sessions.Entry entry, Location at, int seatIndex) {
        Location seatLoc = at.clone().subtract(0, SEAT_DROP, 0);
        ItemDisplay seat = at.getWorld().spawn(seatLoc, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setInvulnerable(true);
            d.getPersistentDataContainer().set(seatKey, PersistentDataType.BYTE, (byte) 1);
        });
        seat.addPassenger(player);
        entry.seat(seat, seatIndex);
        player.playSound(player, Sound.BLOCK_WOOL_PLACE, 0.6f, 0.8f);
        plugin.messages().send(player, "watch.seated");
    }

    private void standUp(Player player, Sessions.Entry entry) {
        Entity seat = entry.seat();
        if (seat != null) {
            seat.removePassenger(player);
            // the seat lives in the same region as the player while they sit on it
            plugin.tasks().entity(seat, seat::remove);
        }
        if (entry.seatIndex() >= 0) freeSeat(entry.arena(), entry.seatIndex());
        entry.seat(null, -1);
    }

    private int claimSeat(Arena arena) {
        int total = arena.seats().size();
        BitSet taken = takenSeats.computeIfAbsent(arena.name(), k -> new BitSet());
        synchronized (taken) {
            if (taken.cardinality() >= total) {
                // stands are full, double up on a random seat rather than turning people away
                return ThreadLocalRandom.current().nextInt(total);
            }
            int start = ThreadLocalRandom.current().nextInt(total);
            int free = taken.nextClearBit(start);
            if (free >= total) free = taken.nextClearBit(0);
            taken.set(free);
            return free;
        }
    }

    private void freeSeat(Arena arena, int index) {
        BitSet taken = takenSeats.get(arena.name());
        if (taken == null) return;
        synchronized (taken) {
            taken.clear(index);
        }
    }

    private ItemStack spyglass() {
        var item = new ItemStack(Material.SPYGLASS);
        item.editMeta(meta -> {
            meta.displayName(plugin.messages().get("watch.spyglass"));
            meta.getPersistentDataContainer().set(spyglassKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }
}
