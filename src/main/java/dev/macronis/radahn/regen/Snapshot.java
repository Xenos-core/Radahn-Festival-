package dev.macronis.radahn.regen;

import dev.macronis.radahn.arena.Cuboid;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The clean copy of an arena, as taken by /radahn arena snapshot.
 * On disk it's snapshots/&lt;arena&gt;.snap, gzipped.
 */
record Snapshot(Cuboid box, List<Slice> slices) {

    private static final int MAGIC = 0x52444E53; // "RDNS"
    private static final int VERSION = 1;

    void write(File file) throws IOException {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath()), 1 << 16)))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(box.world());
            out.writeInt(box.minX());
            out.writeInt(box.minY());
            out.writeInt(box.minZ());
            out.writeInt(box.maxX());
            out.writeInt(box.maxY());
            out.writeInt(box.maxZ());
            out.writeInt(slices.size());
            for (Slice s : slices) {
                out.writeInt(s.chunkX());
                out.writeInt(s.chunkZ());
                out.writeInt(s.palette().length);
                for (String state : s.palette()) out.writeUTF(state);
                out.writeInt(s.data().length);
                out.write(s.data());
            }
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static Snapshot read(File file) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file.toPath()), 1 << 16)))) {
            if (in.readInt() != MAGIC) throw new IOException(file.getName() + " isn't a radahn snapshot");
            int version = in.readInt();
            if (version != VERSION) throw new IOException("unsupported snapshot version " + version);

            var box = new Cuboid(in.readUTF(),
                    in.readInt(), in.readInt(), in.readInt(),
                    in.readInt(), in.readInt(), in.readInt());
            int count = in.readInt();
            var slices = new ArrayList<Slice>(count);
            for (int i = 0; i < count; i++) {
                int cx = in.readInt(), cz = in.readInt();
                String[] palette = new String[in.readInt()];
                for (int p = 0; p < palette.length; p++) palette[p] = in.readUTF();
                byte[] data = new byte[in.readInt()];
                in.readFully(data);
                slices.add(new Slice(cx, cz, palette, data));
            }
            return new Snapshot(box, slices);
        }
    }
}
