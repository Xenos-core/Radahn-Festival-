package dev.macronis.radahn.session;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Everything we need to put a player back the way they were.
 * {@code items} is null when we only promised to bring them back, not their gear
 * (fighters keep their own stuff and lose it if they die).
 */
public record PlayerStash(
        String world, double x, double y, double z, float yaw, float pitch,
        GameMode gameMode,
        byte[] items,
        int level, float exp,
        double health, int food, float saturation,
        boolean allowFlight
) {

    private static final int VERSION = 1;
    private static final int MAX_ITEMS_BYTES = 16 << 20;

    public static PlayerStash capture(Player p, boolean withItems) {
        Location l = p.getLocation();
        return new PlayerStash(
                l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(),
                p.getGameMode(),
                withItems ? ItemStack.serializeItemsAsBytes(p.getInventory().getContents()) : null,
                p.getLevel(), p.getExp(),
                p.getHealth(), p.getFoodLevel(), p.getSaturation(),
                p.getAllowFlight());
    }

    public boolean hasItems() {
        return items != null;
    }

    public Location origin() {
        World w = Bukkit.getWorld(world);
        if (w == null) w = Bukkit.getWorlds().getFirst();
        return new Location(w, x, y, z, yaw, pitch);
    }

    /**
     * Puts their state back. Doesn't teleport, the caller does that async. Player thread only.
     * Fighters (no items) keep whatever XP they have now: it drops with them like their gear.
     */
    public void apply(Player p) {
        if (items != null) {
            p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(items));
            p.setLevel(level);
            p.setExp(exp);
        }
        p.setGameMode(gameMode);
        p.setGravity(true);

        var max = p.getAttribute(Attribute.MAX_HEALTH);
        double cap = max == null ? 20 : max.getValue();
        p.setHealth(Math.max(1, Math.min(cap, health)));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setAllowFlight(allowFlight || gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR);
        p.setFallDistance(0);
        p.setFireTicks(0);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(VERSION);
        out.writeUTF(world);
        out.writeDouble(x);
        out.writeDouble(y);
        out.writeDouble(z);
        out.writeFloat(yaw);
        out.writeFloat(pitch);
        out.writeUTF(gameMode.name());
        out.writeBoolean(items != null);
        if (items != null) {
            out.writeInt(items.length);
            out.write(items);
        }
        out.writeInt(level);
        out.writeFloat(exp);
        out.writeDouble(health);
        out.writeInt(food);
        out.writeFloat(saturation);
        out.writeBoolean(allowFlight);
    }

    static PlayerStash read(DataInputStream in) throws IOException {
        int version = in.readInt();
        if (version != VERSION) throw new IOException("unknown stash version " + version);

        String world = in.readUTF();
        double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
        float yaw = in.readFloat(), pitch = in.readFloat();
        GameMode mode = GameMode.valueOf(in.readUTF());
        byte[] items = null;
        if (in.readBoolean()) {
            int length = in.readInt();
            if (length < 0 || length > MAX_ITEMS_BYTES) throw new IOException("bad item data length " + length);
            items = new byte[length];
            in.readFully(items);
        }
        return new PlayerStash(world, x, y, z, yaw, pitch, mode, items,
                in.readInt(), in.readFloat(), in.readDouble(), in.readInt(), in.readFloat(), in.readBoolean());
    }
}
