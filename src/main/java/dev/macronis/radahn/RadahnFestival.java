package dev.macronis.radahn;

import dev.macronis.radahn.config.FestivalConfig;
import dev.macronis.radahn.config.Messages;
import dev.macronis.radahn.util.Tasks;
import org.bukkit.plugin.java.JavaPlugin;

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

    @Override
    public void onEnable() {
        instance = this;
        tasks = new Tasks(this);

        saveDefaultConfig();
        reloadSettings();

        getLogger().info("The festival grounds are ready. (" + getPluginMeta().getVersion() + ")");
    }

    @Override
    public void onDisable() {
        if (tasks != null) {
            tasks.cancelAll();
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

    public static RadahnFestival get() {
        return instance;
    }
}
