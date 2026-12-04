package dev.macronis.radahn.hook;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

/**
 * Optional Vault economy. Only used for buying keys - prizes are plain commands
 * so servers can hand out whatever they like.
 */
public final class VaultHook {

    private final Economy economy;

    private VaultHook(Economy economy) {
        this.economy = economy;
    }

    public static VaultHook find(Plugin plugin) {
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            return new VaultHook(null);
        }
        var reg = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        if (reg == null) {
            plugin.getLogger().warning("Vault is installed but no economy plugin registered with it, key buying is off.");
            return new VaultHook(null);
        }
        plugin.getLogger().info("Hooked into " + reg.getProvider().getName() + " through Vault.");
        return new VaultHook(reg.getProvider());
    }

    public boolean available() {
        return economy != null;
    }

    public boolean has(OfflinePlayer player, double amount) {
        return economy != null && economy.has(player, amount);
    }

    public boolean withdraw(OfflinePlayer player, double amount) {
        return economy != null && economy.withdrawPlayer(player, amount).transactionSuccess();
    }

    public String format(double amount) {
        return economy != null ? economy.format(amount) : String.format("%,.0f", amount);
    }
}
