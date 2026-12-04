package dev.macronis.radahn.hook;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.Festival;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/**
 * %radahn_keys%, %radahn_wins%, %radahn_kills%, %radahn_deaths%, %radahn_played%,
 * %radahn_phase%, %radahn_arena%, %radahn_players%, %radahn_time%
 */
public final class RadahnExpansion extends PlaceholderExpansion {

    private final RadahnFestival plugin;

    public RadahnExpansion(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    @Override public String getIdentifier() { return "radahn"; }
    @Override public String getAuthor() { return "Macronis"; }
    @Override public String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        Festival f = plugin.festivals().current();
        switch (params.toLowerCase(Locale.ROOT)) {
            case "phase" -> { return f == null ? "idle" : f.phase().name().toLowerCase(Locale.ROOT); }
            case "arena" -> { return f == null ? "" : f.arena().name(); }
            case "players" -> { return f == null ? "0" : String.valueOf(Math.max(f.queue().size(), f.alive().size())); }
            case "time" -> { return f == null ? "0" : String.valueOf(f.secondsLeft()); }
            default -> { }
        }
        if (player == null) return "";
        var profile = plugin.profiles().getOnline(player.getUniqueId()).orElse(null);
        if (profile == null) return "0";
        return switch (params.toLowerCase(Locale.ROOT)) {
            case "keys" -> String.valueOf(profile.keys());
            case "wins" -> String.valueOf(profile.wins());
            case "kills" -> String.valueOf(profile.kills());
            case "deaths" -> String.valueOf(profile.deaths());
            case "played" -> String.valueOf(profile.played());
            default -> null;
        };
    }
}
