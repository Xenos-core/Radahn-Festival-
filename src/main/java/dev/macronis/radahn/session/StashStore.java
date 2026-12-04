package dev.macronis.radahn.session;

import dev.macronis.radahn.RadahnFestival;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Keeps a copy of every stash on disk until the player is properly back.
 * If the server dies mid-festival nobody loses their inventory - it comes back next login.
 * All methods block, call them through Tasks#io.
 */
public final class StashStore {

    private final RadahnFestival plugin;
    private final File dir;

    public StashStore(RadahnFestival plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "stash");
        dir.mkdirs();
    }

    public void write(UUID uuid, PlayerStash stash) {
        File target = file(uuid);
        File tmp = new File(dir, uuid + ".tmp");
        try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath()))))) {
            stash.write(out);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't write stash for " + uuid, e);
            return;
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't move stash into place for " + uuid, e);
        }
    }

    public Optional<PlayerStash> read(UUID uuid) {
        File f = file(uuid);
        if (!f.exists()) return Optional.empty();
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(f.toPath()))))) {
            return Optional.of(PlayerStash.read(in));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Stash for " + uuid + " is unreadable, keeping the file for manual recovery", e);
            return Optional.empty();
        }
    }

    public void delete(UUID uuid) {
        try {
            Files.deleteIfExists(file(uuid).toPath());
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Couldn't delete stash for " + uuid, e);
        }
    }

    private File file(UUID uuid) {
        return new File(dir, uuid + ".dat");
    }
}
