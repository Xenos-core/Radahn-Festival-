package dev.macronis.radahn;

import dev.macronis.radahn.command.RadahnCommand;
import dev.macronis.radahn.config.FestivalConfig;
import dev.macronis.radahn.config.Messages;
import dev.macronis.radahn.hook.VaultHook;
import dev.macronis.radahn.keys.KeyService;
import dev.macronis.radahn.profile.ProfileService;
import dev.macronis.radahn.storage.Database;
import dev.macronis.radahn.storage.ProfileRepository;
import dev.macronis.radahn.util.Tasks;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

/**
 * The Festival of Radahn.
 *
 * @author Macronis
 */
public final class RadahnFestival extends JavaPlugin {

    private static RadahnFestival instance;

    private FestivalConfig festivalConfig;
    private Messages messages;
    private Tasks tasks;
    private Database database;
    private ProfileService profiles;
    private KeyService keys;

    @Override
    public void onEnable() {
        instance = this;
        tasks = new Tasks(this);

        saveDefaultConfig();
        reloadSettings();

        try {
            database = new Database(getDataFolder(), festivalConfig.storage());
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Database didn't start, disabling. Check the storage section in config.yml", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        profiles = new ProfileService(this, new ProfileRepository(database));
        keys = new KeyService(this, profiles, VaultHook.find(this));
        getServer().getPluginManager().registerEvents(profiles, this);

        RadahnCommand.register(this);

        getLogger().info("The festival grounds are ready. (" + getPluginMeta().getVersion() + ")");
    }

    @Override
    public void onDisable() {
        if (profiles != null) {
            profiles.flush();
        }
        if (tasks != null) {
            tasks.cancelAll();
        }
        if (database != null) {
            database.close();
        }
        instance = null;
    }

    public void reloadSettings() {
        reloadConfig();
        festivalConfig = FestivalConfig.load(getConfig());
        messages = Messages.load(this);
    }

    public FestivalConfig settings() {
        return festivalConfig;
    }

    public Messages messages() {
        return messages;
    }

    public Tasks tasks() {
        return tasks;
    }

    public ProfileService profiles() {
        return profiles;
    }

    public KeyService keys() {
        return keys;
    }

    public static RadahnFestival get() {
        return instance;
    }
}
