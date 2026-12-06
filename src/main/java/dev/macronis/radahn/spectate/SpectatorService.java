package dev.macronis.radahn.spectate;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.festival.Phase;
import dev.macronis.radahn.session.PlayerStash;
import dev.macronis.radahn.session.Role;
import dev.macronis.radahn.session.Sessions;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The stands. Spectators aren't in spectator mode - they're dropped into the arena's
 * stands zone with a spyglass, can walk around in it, and can't get out until they /leave.
 * The rules live in {@link SpectatorListener}.
 */
public final class SpectatorService {

    public enum WatchResult { OK, ALREADY_IN, NO_STANDS, BANNED, NOT_LIVE }

    private final RadahnFestival plugin;
    private final Sessions sessions;
    private final NamespacedKey spyglassKey;

    public SpectatorService(RadahnFestival plugin, Sessions sessions) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.spyglassKey = new NamespacedKey(plugin, "spyglass");
    }

    /** Call on the player's thread. */
    public WatchResult watch(Player player, Arena arena) {
        if (arena.stands() == null || arena.standSpawns().isEmpty()) return WatchResult.NO_STANDS;
        if (!live(arena)) {
            // replied here so callers that don't know NOT_LIVE still say something
            plugin.messages().send(player, "watch.not-live");
            return WatchResult.NOT_LIVE;
        }
        var profile = plugin.profiles().get(player);
        if (profile != null && profile.banned()) return WatchResult.BANNED;
        if (plugin.festivals().queued(player.getUniqueId())) return WatchResult.ALREADY_IN;

        Location target = randomSpawn(arena);
        if (target == null) return WatchResult.NO_STANDS;

        PlayerStash stash = PlayerStash.capture(player, true);
        Sessions.Entry entry = sessions.join(player, arena, Role.SPECTATOR, stash);
        if (entry == null) return WatchResult.ALREADY_IN;

        // disk copy first - if anything below blows up their stuff is safe
        plugin.stashes().save(player.getUniqueId(), stash);

        prepare(player);
        entry.releasing(true);
        player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN)
                .whenComplete((ok, err) -> entry.releasing(false));
        return WatchResult.OK;
    }

    /**
     * Gives back everything and sends them home. Player thread only.
     * Eliminated fighters go through here too once the fight layer lands.
     */
    public void leave(Player player) {
        Sessions.Entry entry = sessions.remove(player.getUniqueId());
        if (entry == null) return;
        entry.releasing(true);

        PlayerStash stash = entry.stash();
        if (stash == null) return;

        clean(player);
        // all they hold in the stands is our spyglass
        player.getInventory().clear();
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
        clean(player);
        player.getInventory().clear();
        if (entry.stash() != null) entry.stash().apply(player);
    }

    /**
     * An eliminated fighter joins the crowd. They keep their fighter stash (location only),
     * their gear already went to the arena floor. Player thread, right after respawn.
     */
    public void adopt(Player player, Sessions.Entry entry) {
        entry.role(Role.SPECTATOR);
        prepare(player);
        Location target = randomSpawn(entry.arena());
        if (target != null && !entry.arena().inStands(player.getLocation())) {
            entry.releasing(true);
            player.teleportAsync(target, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((ok, err) -> entry.releasing(false));
        }
        plugin.messages().send(player, "watch.eliminated");
    }

    /** Where to put someone who somehow ended up outside the stands. */
    public Location randomSpawn(Arena arena) {
        return randomSpawnIn(arena.standSpawns());
    }

    public Location randomSpawnIn(List<Spot> spots) {
        List<Spot> snapshot = List.copyOf(spots);
        if (snapshot.isEmpty()) return null;
        return snapshot.get(ThreadLocalRandom.current().nextInt(snapshot.size())).toLocation();
    }

    private boolean live(Arena arena) {
        var f = plugin.festivals().current();
        return f != null && f.arena() == arena && f.phase() != Phase.ENDING;
    }

    public boolean isSpyglass(ItemStack item) {
        return item != null && item.getType() == Material.SPYGLASS
                && item.getPersistentDataContainer().has(spyglassKey);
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
        var max = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(max == null ? 20 : max.getValue());
        player.setFoodLevel(20);
        player.setSaturation(20f);
    }

    private void clean(Player player) {
        player.closeInventory();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFireTicks(0);
        player.setFallDistance(0);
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
