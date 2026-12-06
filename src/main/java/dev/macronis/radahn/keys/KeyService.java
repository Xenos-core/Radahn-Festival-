package dev.macronis.radahn.keys;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.hook.VaultHook;
import dev.macronis.radahn.profile.FestivalProfile;
import dev.macronis.radahn.profile.ProfileService;
import org.bukkit.entity.Player;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Festival keys. They're just a number in the player's profile - nothing to dupe,
 * nothing to lose in a chest.
 */
public final class KeyService {

    public enum BuyResult { OK, DISABLED, NO_ECONOMY, NOT_ENOUGH_MONEY, FAILED }

    public enum Edit { GIVE, TAKE, SET }

    private final RadahnFestival plugin;
    private final ProfileService profiles;
    private final VaultHook vault;

    public KeyService(RadahnFestival plugin, ProfileService profiles, VaultHook vault) {
        this.plugin = plugin;
        this.profiles = profiles;
        this.vault = vault;
    }

    public int keys(Player player) {
        FestivalProfile p = profiles.get(player);
        return p == null ? 0 : p.keys();
    }

    /** Takes one key for joining. False if they don't have one. */
    public boolean spend(Player player) {
        FestivalProfile p = profiles.get(player);
        return p != null && p.takeKeys(1);
    }

    public void refund(UUID uuid) {
        if (profiles.editOnline(uuid, p -> p.addKeys(1)).isEmpty()) {
            plugin.tasks().io(() -> offlineAdd(uuid, 1));
        }
    }

    /** Must be called on the player's own thread, economy plugins aren't all thread safe. */
    public BuyResult buy(Player player, int amount) {
        double price = plugin.settings().keys().price();
        if (price < 0) return BuyResult.DISABLED;
        if (!vault.available()) return BuyResult.NO_ECONOMY;

        FestivalProfile profile = profiles.get(player);
        if (profile == null) return BuyResult.FAILED;

        double total = price * amount;
        if (!vault.has(player, total)) return BuyResult.NOT_ENOUGH_MONEY;
        if (!vault.withdraw(player, total)) return BuyResult.FAILED;

        profile.addKeys(amount);
        return BuyResult.OK;
    }

    public double price(int amount) {
        return plugin.settings().keys().price() * amount;
    }

    public String formatMoney(double amount) {
        return vault.format(amount);
    }

    /**
     * Admin edit by name. Online players change in memory, offline ones straight in the db.
     * Completes with the new key count, or -1 if we've never seen that player.
     */
    public CompletableFuture<Integer> edit(String name, Edit edit, int amount) {
        return profiles.lookup(name).thenApply(found -> {
            if (found.isEmpty()) return -1;
            FestivalProfile p = found.get();

            var online = profiles.editOnline(p.uuid(), live -> apply(live, edit, amount));
            if (online.isPresent()) return online.get();

            // offline: the profile we got is a fresh db copy, write the change straight back
            int result = apply(p, edit, amount);
            try {
                var repo = profiles.repository();
                boolean saved = switch (edit) {
                    case GIVE -> repo.addKeysOffline(p.uuid(), amount);
                    case TAKE -> repo.addKeysOffline(p.uuid(), -amount);
                    case SET -> repo.setKeysOffline(p.uuid(), result);
                };
                if (!saved) return -1;
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Couldn't edit keys for " + name, e);
                return -1;
            }
            return result;
        });
    }

    private static int apply(FestivalProfile p, Edit edit, int amount) {
        return switch (edit) {
            case GIVE -> p.addKeys(amount);
            case TAKE -> p.addKeys(-amount);
            case SET -> {
                p.setKeys(amount);
                yield p.keys();
            }
        };
    }

    private void offlineAdd(UUID uuid, int delta) {
        try {
            profiles.repository().addKeysOffline(uuid, delta);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "Couldn't refund a key to " + uuid, e);
        }
    }
}
