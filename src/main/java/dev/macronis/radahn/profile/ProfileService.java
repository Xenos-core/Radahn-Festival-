package dev.macronis.radahn.profile;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.storage.ProfileRepository;
import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.connection.PlayerLoginConnection;
import io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Keeps online players' profiles in memory and writes them back in the background.
 * Loading happens in the async pre-login event, so by the time someone is actually
 * in the world their keys are already there.
 */
public final class ProfileService implements Listener {

    private final RadahnFestival plugin;
    private final ProfileRepository repo;
    private final Map<UUID, FestivalProfile> online = new ConcurrentHashMap<>();
    // set on quit, cleared on pre-login: a quit save only drops the profile if nobody came back since
    private final Map<UUID, Object> quitting = new ConcurrentHashMap<>();
    private final ScheduledTask autosave;

    public ProfileService(RadahnFestival plugin, ProfileRepository repo) {
        this.plugin = plugin;
        this.repo = repo;

        this.autosave = plugin.getServer().getAsyncScheduler().runAtFixedRate(plugin, t -> saveDirty(),
                5, 5, TimeUnit.MINUTES);
    }

    public FestivalProfile get(Player player) {
        return online.get(player.getUniqueId());
    }

    public Optional<FestivalProfile> getOnline(UUID uuid) {
        return Optional.ofNullable(online.get(uuid));
    }

    /**
     * Runs {@code change} on the cached profile, atomically with it being dropped on quit,
     * so the quit save always sees the change. Empty if there's no cached profile.
     */
    public <T> Optional<T> editOnline(UUID uuid, Function<FestivalProfile, T> change) {
        List<T> out = new ArrayList<>(1);
        online.computeIfPresent(uuid, (k, p) -> {
            out.add(change.apply(p));
            return p;
        });
        return out.isEmpty() ? Optional.empty() : Optional.ofNullable(out.getFirst());
    }

    /** Online cache first, database second. Completes on the io pool. */
    public CompletableFuture<Optional<FestivalProfile>> lookup(String name) {
        var player = plugin.getServer().getPlayerExact(name);
        if (player != null && online.containsKey(player.getUniqueId())) {
            return CompletableFuture.completedFuture(Optional.of(online.get(player.getUniqueId())));
        }
        return plugin.tasks().io(() -> {
            try {
                return repo.findByName(name).map(p -> online.getOrDefault(p.uuid(), p));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Lookup failed for " + name, e);
                return Optional.<FestivalProfile>empty();
            }
        });
    }

    public ProfileRepository repository() {
        return repo;
    }

    // --- lifecycle ---------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;

        UUID uuid = event.getUniqueId();
        quitting.remove(uuid);
        // they quit and came straight back, the old profile is still here
        if (online.containsKey(uuid)) return;

        try {
            online.putIfAbsent(uuid, loadOrCreate(uuid, event.getName()));
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't load festival data for " + event.getName(), e);
        }
    }

    // a later check (whitelist, ban, full server) turned them away after we loaded them
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoginDenied(PlayerConnectionValidateLoginEvent event) {
        if (event.isAllowed()) return;
        PlayerProfile who = switch (event.getConnection()) {
            case PlayerLoginConnection c -> c.getAuthenticatedProfile();
            case PlayerConfigurationConnection c -> c.getProfile();
            default -> null;
        };
        if (who == null || who.getId() == null) return;
        UUID uuid = who.getId();
        if (plugin.getServer().getPlayer(uuid) != null) return;
        FestivalProfile profile = online.get(uuid);
        if (profile != null) release(uuid, profile);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        FestivalProfile profile = online.get(player.getUniqueId());
        if (profile != null) {
            profile.name(player.getName());
            return;
        }
        // pre-login load failed, give it one more go in the background
        UUID uuid = player.getUniqueId();
        plugin.tasks().io(() -> {
            try {
                FestivalProfile loaded = loadOrCreate(uuid, player.getName());
                if (!player.isOnline()) return;
                online.putIfAbsent(uuid, loaded);
                // they left while we were loading, don't keep it around
                if (!player.isOnline()) release(uuid, online.get(uuid));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "Still can't load festival data for " + player.getName(), e);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        FestivalProfile profile = online.get(uuid);
        if (profile != null) release(uuid, profile);
    }

    /** Saves and drops the profile, unless they logged back in meanwhile. */
    private void release(UUID uuid, FestivalProfile profile) {
        if (profile == null) return;
        Object marker = new Object();
        quitting.put(uuid, marker);

        plugin.tasks().io(() -> {
            save(profile);
            boolean[] dropped = {false};
            online.computeIfPresent(uuid, (k, current) -> {
                if (current != profile || plugin.getServer().getPlayer(k) != null) return current;
                if (!quitting.remove(k, marker)) return current;
                dropped[0] = true;
                return null;
            });
            // an admin may have edited them in the gap, catch that too
            if (dropped[0]) save(profile);
            else quitting.remove(uuid, marker);
        });
    }

    private FestivalProfile loadOrCreate(UUID uuid, String name) throws SQLException {
        var existing = repo.find(uuid);
        if (existing.isPresent()) {
            existing.get().name(name);
            repo.seen(uuid);
            return existing.get();
        }
        return repo.create(uuid, name, plugin.settings().keys().firstJoinFree());
    }

    // --- saving ------------------------------------------------------------

    private void save(FestivalProfile profile) {
        if (!profile.consumeDirty()) return;
        try {
            repo.save(profile);
        } catch (SQLException e) {
            profile.markDirty();
            plugin.getLogger().log(Level.WARNING, "Couldn't save " + profile.name() + ", will retry", e);
        }
    }

    private void saveDirty() {
        List<FestivalProfile> batch = new ArrayList<>();
        for (FestivalProfile p : online.values()) {
            if (p.consumeDirty()) batch.add(p);
        }
        if (batch.isEmpty()) return;
        try {
            repo.saveAll(batch);
        } catch (SQLException e) {
            batch.forEach(FestivalProfile::markDirty);
            plugin.getLogger().log(Level.WARNING, "Autosave failed for " + batch.size() + " profiles", e);
        }
    }

    public void stopAutosave() {
        autosave.cancel();
    }

    /** Blocking, only for shutdown. */
    public void flush() {
        saveDirty();
    }
}
