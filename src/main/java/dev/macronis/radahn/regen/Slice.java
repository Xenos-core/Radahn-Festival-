package dev.macronis.radahn.regen;

import java.io.ByteArrayOutputStream;

/**
 * One chunk's worth of an arena snapshot.
 * Blocks are palette indices, varint packed, walked y -> z -> x inside the chunk's
 * share of the arena box. Most arenas have a few dozen block types, so nearly
 * every block costs a single byte.
 */
record Slice(int chunkX, int chunkZ, String[] palette, byte[] data) {

    long key() {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    static void writeVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /** Tiny cursor over {@link #data}, so the restore loop can pause and resume anywhere. */
    static final class Reader {
        private final byte[] data;
        private int pos;

        Reader(byte[] data) {
            this.data = data;
        }

        int next() {
            int value = 0, shift = 0;
            byte b;
            do {
                b = data[pos++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            return value;
        }
    }
}
