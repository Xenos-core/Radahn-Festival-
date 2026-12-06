package dev.macronis.radahn.arena;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.config.FestivalConfig;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * arenas.yml. Saving is debounced and done off-thread, setup commands can fire
 * a bunch of edits in a row without hammering the disk.
 */
public final class ArenaManager {

    private final RadahnFestival plugin;
    private final File file;
    private final Map<String, Arena> arenas = new ConcurrentHashMap<>();
    private final AtomicBoolean saveQueued = new AtomicBoolean();
    private final AtomicInteger rotation = new AtomicInteger();
    // each serialized copy gets a version, a late debounced write never overwrites a newer one
    private final Object versionLock = new Object();
    private long version;
    private long written;

    public ArenaManager(RadahnFestival plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "arenas.yml");
    }

    public Optional<Arena> get(String name) {
        return Optional.ofNullable(arenas.get(name.toLowerCase(Locale.ROOT)));
    }

    public Collection<Arena> all() {
        return arenas.values();
    }

    public Arena create(String name, String world) {
        var arena = new Arena(name.toLowerCase(Locale.ROOT), world);
        arenas.put(arena.name(), arena);
        save();
        return arena;
    }

    public boolean delete(String name) {
        boolean removed = arenas.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (removed) save();
        return removed;
    }

    /** The arena whose zone a location falls in, if any. A handful of arenas at most, a loop is fine. */
    public Arena at(Location loc) {
        for (Arena a : arenas.values()) {
            Zone z = a.zone();
            if (z != null && z.contains(loc)) return a;
        }
        return null;
    }

    /**
     * Next arena for a festival: ready, fully set up, not being reset.
     * Rotation walks them in name order so every arena gets its turn.
     */
    public Arena pick(FestivalConfig.ArenaPick mode, int minPlayers) {
        List<Arena> options = arenas.values().stream()
                .filter(a -> a.status() == Arena.Status.READY && a.playable(minPlayers))
                .sorted(Comparator.comparing(Arena::name))
                .toList();
        if (options.isEmpty()) return null;
        if (mode == FestivalConfig.ArenaPick.RANDOM) {
            return options.get(ThreadLocalRandom.current().nextInt(options.size()));
        }
        return options.get(Math.floorMod(rotation.getAndIncrement(), options.size()));
    }

    // --- io ----------------------------------------------------------------

    public void load() {
        arenas.clear();
        if (!file.exists()) return;

        var yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("arenas");
        if (root == null) return;

        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            try {
                String world = s.getString("world");
                var arena = new Arena(key.toLowerCase(Locale.ROOT), world);
                if (s.isString("zone")) arena.zone(Zone.parse(world, s.getString("zone")));
                if (s.isString("no-leave")) arena.noLeave(Zone.parse(world, s.getString("no-leave")));
                if (s.isString("stands")) arena.stands(Zone.parse(world, s.getString("stands")));
                arena.dirty(s.getBoolean("dirty"));
                s.getStringList("spawns").forEach(raw -> arena.spawns().add(Spot.parse(world, raw)));
                s.getStringList("stand-spawns").forEach(raw -> arena.standSpawns().add(Spot.parse(world, raw)));
                for (String raw : s.getStringList("sturdy-blocks")) {
                    Material m = Material.matchMaterial(raw);
                    if (m != null && m.isBlock()) arena.sturdy().add(m);
                }
                arenas.put(arena.name(), arena);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Skipping broken arena '" + key + "' in arenas.yml", e);
            }
        }
        plugin.getLogger().info("Loaded " + arenas.size() + " arena(s).");
    }

    public void save() {
        if (!saveQueued.compareAndSet(false, true)) return;
        // half a second is plenty to batch a burst of addspawn commands
        plugin.tasks().globalLater(10, () -> {
            saveQueued.set(false);
            Stamped data = stamp();
            plugin.tasks().io(() -> write(data));
        });
    }

    /** Blocking write, used on shutdown. */
    public void saveNow() {
        write(stamp());
    }

    private record Stamped(long version, String data) {}

    private Stamped stamp() {
        synchronized (versionLock) {
            return new Stamped(++version, serialize());
        }
    }

    private String serialize() {
        var yaml = new YamlConfiguration();
        for (Arena a : arenas.values()) {
            String path = "arenas." + a.name();
            yaml.set(path + ".world", a.world());
            if (a.zone() != null) yaml.set(path + ".zone", a.zone().serialize());
            if (a.noLeave() != null) yaml.set(path + ".no-leave", a.noLeave().serialize());
            if (a.stands() != null) yaml.set(path + ".stands", a.stands().serialize());
            if (a.dirty()) yaml.set(path + ".dirty", true);
            yaml.set(path + ".spawns", a.spawns().stream().map(Spot::serialize).toList());
            yaml.set(path + ".stand-spawns", a.standSpawns().stream().map(Spot::serialize).toList());
            if (!a.sturdy().isEmpty()) yaml.set(path + ".sturdy-blocks", a.sturdy().stream().map(m -> m.getKey().toString()).sorted().toList());
        }
        return yaml.saveToString();
    }

    private synchronized void write(Stamped stamped) {
        if (stamped.version() <= written) return;
        try {
            // write to a temp file first so a crash mid-save can't eat the arenas
            File tmp = new File(file.getParentFile(), "arenas.yml.tmp");
            Files.writeString(tmp.toPath(), stamped.data(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            written = stamped.version();
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save arenas.yml", e);
        }
    }
}
