package dev.macronis.radahn;

import dev.macronis.radahn.arena.ArenaManager;
import dev.macronis.radahn.arena.setup.AdminOutline;
import dev.macronis.radahn.arena.setup.SetupService;
import dev.macronis.radahn.command.RadahnCommand;
import dev.macronis.radahn.festival.FestivalService;
import dev.macronis.radahn.festival.cinematic.stage.Stages;
import dev.macronis.radahn.hook.RadahnExpansion;
import dev.macronis.radahn.menu.MenuListener;
import dev.macronis.radahn.festival.FighterListener;
import dev.macronis.radahn.festival.GuardListener;
import dev.macronis.radahn.config.FestivalConfig;
import dev.macronis.radahn.config.Messages;
import dev.macronis.radahn.hook.VaultHook;
import dev.macronis.radahn.keys.KeyService;
import dev.macronis.radahn.profile.ProfileService;
import dev.macronis.radahn.regen.RegenService;
import dev.macronis.radahn.session.Recovery;
import dev.macronis.radahn.session.Sessions;
import dev.macronis.radahn.session.StashStore;
import dev.macronis.radahn.spectate.SpectatorListener;
import dev.macronis.radahn.spectate.SpectatorService;
import dev.macronis.radahn.storage.Database;
import dev.macronis.radahn.storage.ProfileRepository;
import dev.macronis.radahn.util.Tasks;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * The Festival of Radahn.
 *
 * @author Macronis
 */
public final class RadahnFestival extends JavaPlugin {

    private static RadahnFestival instance;

    private volatile FestivalConfig festivalConfig;
    private volatile Messages messages;
    private Tasks tasks;
    private Database database;
    private ProfileService profiles;
    private KeyService keys;
    private ArenaManager arenas;
    private RegenService regen;
    private SetupService setup;
    private AdminOutline outlines;
    private Sessions sessions;
    private StashStore stashes;
    private SpectatorService spectators;
    private FestivalService festivals;
    private Stages stages;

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

        arenas = new ArenaManager(this);
        arenas.load();
        regen = new RegenService(this);
        arenas.all().forEach(a -> a.snapshotted(regen.hasSnapshot(a)));
        // give worlds a moment to settle before we start writing blocks
        tasks.globalLater(100, regen::restoreDirty);
        setup = new SetupService(this);
        outlines = new AdminOutline(this);

        stages = new Stages(this);
        sessions = new Sessions();
        stashes = new StashStore(this);
        spectators = new SpectatorService(this, sessions);
        festivals = new FestivalService(this, sessions);

        var pm = getServer().getPluginManager();
        pm.registerEvents(stages, this);
        pm.registerEvents(profiles, this);
        pm.registerEvents(setup, this);
        pm.registerEvents(outlines, this);
        pm.registerEvents(new SpectatorListener(this, sessions), this);
        pm.registerEvents(new FighterListener(this, sessions, festivals), this);
        pm.registerEvents(new GuardListener(this, sessions, festivals), this);
        pm.registerEvents(new Recovery(this), this);
        pm.registerEvents(new MenuListener(), this);
        if (pm.isPluginEnabled("PlaceholderAPI")) {
            new RadahnExpansion(this).register();
            getLogger().info("Hooked into PlaceholderAPI.");
        }

        RadahnCommand.register(this);

        getLogger().info("The festival grounds are ready. (" + getPluginMeta().getVersion() + ")");
    }

    @Override
    public void onDisable() {
        // festivals and stages first, they refund keys and may queue io for offline players
        if (festivals != null) {
            festivals.shutdown();
        }
        if (stages != null) {
            stages.shutdown();
        }
        if (regen != null) {
            regen.shutdown();
        }
        if (outlines != null) {
            outlines.shutdown();
        }
        if (profiles != null) {
            profiles.stopAutosave();
        }
        if (tasks != null) {
            tasks.cancelAll();
        }
        if (arenas != null) {
            arenas.saveNow();
        }
        // runs on this thread, so it still works with the io pool shut down
        if (profiles != null) {
            profiles.flush();
        }
        if (stashes != null) {
            stashes.close();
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

    /** Reads the files on the io pool, then swaps both in. */
    public CompletableFuture<Void> reloadSettingsAsync() {
        return tasks.io(() -> {
            reloadConfig();
            FestivalConfig config = FestivalConfig.load(getConfig());
            Messages loaded = Messages.load(this);
            festivalConfig = config;
            messages = loaded;
        });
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

    public ArenaManager arenas() {
        return arenas;
    }

    public RegenService regen() {
        return regen;
    }

    public SetupService setup() {
        return setup;
    }

    public AdminOutline outlines() {
        return outlines;
    }

    public Sessions sessions() {
        return sessions;
    }

    public StashStore stashes() {
        return stashes;
    }

    public SpectatorService spectators() {
        return spectators;
    }

    public FestivalService festivals() {
        return festivals;
    }

    public Stages stages() {
        return stages;
    }

    public static RadahnFestival get() {
        return instance;
    }
}
