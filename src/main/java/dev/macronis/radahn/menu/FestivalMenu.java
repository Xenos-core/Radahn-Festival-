package dev.macronis.radahn.menu;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.Festival;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * The /radahn menu. Every button just runs the matching command, so the menu
 * can never drift from what the commands actually do.
 */
public final class FestivalMenu implements InventoryHolder {

    private static final ItemStack FILLER = filler();

    private final Inventory inventory;
    private final Map<Integer, String> actions;

    private FestivalMenu(RadahnFestival plugin, Player player) {
        this.inventory = Bukkit.createInventory(this, 27, plugin.messages().get("menu.title"));
        for (int i = 0; i < 27; i++) inventory.setItem(i, FILLER);

        Festival f = plugin.festivals().current();
        boolean queued = plugin.festivals().queued(player.getUniqueId());
        var profile = plugin.profiles().get(player);

        TagResolver status = TagResolver.resolver(
                Placeholder.unparsed("phase", f == null ? "-" : f.phase().name().toLowerCase()),
                Placeholder.unparsed("arena", f == null ? "-" : f.arena().name()),
                Placeholder.unparsed("players", String.valueOf(f == null ? 0 : Math.max(f.queue().size(), f.alive().size()))),
                Placeholder.unparsed("time", f == null ? "-" : f.secondsLeft() + "s"),
                Placeholder.unparsed("keys", String.valueOf(profile == null ? 0 : profile.keys())),
                Placeholder.unparsed("price", plugin.keys().formatMoney(plugin.keys().price(1))),
                Placeholder.unparsed("wins", String.valueOf(profile == null ? 0 : profile.wins())),
                Placeholder.unparsed("kills", String.valueOf(profile == null ? 0 : profile.kills())));

        put(plugin, 4, f == null ? Material.CLOCK : Material.RECOVERY_COMPASS, f == null ? "menu.status-idle" : "menu.status", status);
        put(plugin, 10, queued ? Material.BARRIER : Material.NETHERITE_SWORD, queued ? "menu.leave" : "menu.join", status);
        put(plugin, 11, Material.SPYGLASS, "menu.watch", status);
        put(plugin, 12, Material.TRIAL_KEY, "menu.keys", status);
        put(plugin, 14, Material.PLAYER_HEAD, "menu.stats", status);
        put(plugin, 15, Material.GOLDEN_HELMET, "menu.top", status);
        put(plugin, 16, Material.WRITTEN_BOOK, "menu.how", status);

        this.actions = Map.of(
                10, queued ? "leave" : "radahn join",
                11, "radahn watch",
                12, "radahn buykey 1",
                14, "radahn stats",
                15, "radahn top",
                16, "radahn help");
    }

    public static void open(RadahnFestival plugin, Player player) {
        plugin.tasks().entity(player, () -> player.openInventory(new FestivalMenu(plugin, player).getInventory()));
    }

    /** Called from the click listener, on the player's thread. */
    void click(Player player, int slot) {
        String command = actions.get(slot);
        if (command == null) return;
        player.closeInventory();
        player.playSound(player, Sound.UI_BUTTON_CLICK, 0.6f, 1f);
        player.performCommand(command);
    }

    private void put(RadahnFestival plugin, int slot, Material type, String key, TagResolver tags) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(noItalic(plugin.messages().get(key + ".name", tags)));
            List<Component> lore = plugin.messages().lines(key + ".lore", tags).stream().map(FestivalMenu::noItalic).toList();
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.values());
        });
        inventory.setItem(slot, item);
    }

    private static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static ItemStack filler() {
        ItemStack pane = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        pane.editMeta(meta -> meta.displayName(Component.empty()));
        return pane;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
