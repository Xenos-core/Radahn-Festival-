package dev.macronis.radahn.arena.setup;

import dev.macronis.radahn.RadahnFestival;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Radahn wand and per-admin corner selections.
 * Left click = corner 1, right click = corner 2.
 */
public final class SetupService implements Listener {

    public record Selection(Location first, Location second) {
        public boolean complete() {
            return first != null && second != null && first.getWorld().equals(second.getWorld());
        }
    }

    private final RadahnFestival plugin;
    private final NamespacedKey wandKey;
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();

    public SetupService(RadahnFestival plugin) {
        this.plugin = plugin;
        this.wandKey = new NamespacedKey(plugin, "wand");
    }

    public ItemStack wand() {
        var item = new ItemStack(Material.BREEZE_ROD);
        item.editMeta(meta -> {
            meta.displayName(plugin.messages().get("wand.name"));
            meta.lore(List.of(plugin.messages().get("wand.lore")));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    public boolean isWand(ItemStack item) {
        return item != null && item.getType() == Material.BREEZE_ROD
                && item.getPersistentDataContainer().has(wandKey);
    }

    public Selection selection(Player player) {
        return selections.getOrDefault(player.getUniqueId(), new Selection(null, null));
    }

    public void setCorner(Player player, int which, Location at) {
        Location block = at.toBlockLocation();
        selections.compute(player.getUniqueId(), (id, old) -> {
            Selection s = old == null ? new Selection(null, null) : old;
            return which == 1 ? new Selection(block, s.second()) : new Selection(s.first(), block);
        });
        plugin.messages().send(player, "wand.corner",
                Placeholder.unparsed("corner", String.valueOf(which)),
                Placeholder.unparsed("x", String.valueOf(block.getBlockX())),
                Placeholder.unparsed("y", String.valueOf(block.getBlockY())),
                Placeholder.unparsed("z", String.valueOf(block.getBlockZ())));
        plugin.outlines().selection(player);
    }

    public void clear(Player player) {
        selections.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;
        if (!isWand(event.getItem())) return;

        Player player = event.getPlayer();
        if (!player.hasPermission("radahn.admin")) return;

        event.setCancelled(true);
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            setCorner(player, 1, event.getClickedBlock().getLocation());
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            setCorner(player, 2, event.getClickedBlock().getLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        selections.remove(event.getPlayer().getUniqueId());
    }
}
