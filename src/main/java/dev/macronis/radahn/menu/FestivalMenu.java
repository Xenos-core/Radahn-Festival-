package dev.macronis.radahn.menu;

import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.Festival;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The /radahn menu. Every button just runs the matching command, so the menu
 * can never drift from what the commands actually do.
 */
@SuppressWarnings("UnstableApiUsage")
public final class FestivalMenu implements InventoryHolder {

    private static final int SIZE = 45;
    private static final String CLOSE = "";
    // the frame runs light blue -> blue -> purple, left to right
    private static final Material[] FRAME = {
            Material.LIGHT_BLUE_STAINED_GLASS_PANE, Material.LIGHT_BLUE_STAINED_GLASS_PANE, Material.LIGHT_BLUE_STAINED_GLASS_PANE,
            Material.BLUE_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE,
            Material.PURPLE_STAINED_GLASS_PANE, Material.PURPLE_STAINED_GLASS_PANE, Material.PURPLE_STAINED_GLASS_PANE};

    private final Inventory inventory;
    private final Map<Integer, String> actions = new HashMap<>();

    private FestivalMenu(RadahnFestival plugin, Player player) {
        this.inventory = Bukkit.createInventory(this, SIZE, plugin.messages().get("menu.title"));
        frame();

        Festival f = plugin.festivals().current();
        boolean queued = plugin.festivals().queued(player.getUniqueId());
        var profile = plugin.profiles().get(player);

        TagResolver status = TagResolver.resolver(
                Placeholder.unparsed("phase", f == null ? "-" : f.phase().name().toLowerCase(Locale.ROOT)),
                Placeholder.unparsed("arena", f == null ? "-" : f.arena().name()),
                Placeholder.unparsed("players", String.valueOf(f == null ? 0 : Math.max(f.queue().size(), f.alive().size()))),
                Placeholder.unparsed("time", f == null ? "-" : f.secondsLeft() + "s"),
                Placeholder.unparsed("keys", String.valueOf(profile == null ? 0 : profile.keys())),
                Placeholder.unparsed("price", plugin.keys().formatMoney(plugin.keys().price(1))),
                Placeholder.unparsed("wins", String.valueOf(profile == null ? 0 : profile.wins())),
                Placeholder.unparsed("kills", String.valueOf(profile == null ? 0 : profile.kills())));

        put(plugin, 4, item(f == null ? Material.CLOCK : Material.RECOVERY_COMPASS, f != null),
                f == null ? "menu.status-idle" : "menu.status", status, null);

        put(plugin, 20, item(queued ? Material.IRON_DOOR : Material.NETHER_STAR, !queued),
                queued ? "menu.leave" : "menu.join", status, queued ? "leave" : "radahn join");
        put(plugin, 22, item(Material.SPYGLASS, false), "menu.watch", status, "radahn watch");
        put(plugin, 24, item(Material.TRIAL_KEY, false), "menu.keys", status, "radahn buykey 1");

        ItemStack head = item(Material.PLAYER_HEAD, false);
        head.setData(DataComponentTypes.PROFILE, ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
        put(plugin, 29, head, "menu.stats", status, "radahn stats");
        put(plugin, 31, item(Material.BEACON, false), "menu.top", status, "radahn top");
        put(plugin, 33, item(Material.ENCHANTED_BOOK, false), "menu.how", status, "radahn help");

        put(plugin, 40, item(Material.BARRIER, false), "menu.close", status, CLOSE);
    }

    public static void open(RadahnFestival plugin, Player player) {
        plugin.tasks().entity(player, () -> {
            player.openInventory(new FestivalMenu(plugin, player).getInventory());
            player.playSound(player, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.5f, 1.4f);
        });
    }

    /** Called from the click listener, on the player's thread. */
    void click(Player player, int slot) {
        String command = actions.get(slot);
        if (command == null) return;
        player.closeInventory();
        player.playSound(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.5f);
        if (!command.equals(CLOSE)) player.performCommand(command);
    }

    private void frame() {
        for (int col = 0; col < 9; col++) {
            ItemStack pane = pane(FRAME[col]);
            inventory.setItem(col, pane);
            inventory.setItem(SIZE - 9 + col, pane);
        }
        for (int row = 1; row < SIZE / 9 - 1; row++) {
            inventory.setItem(row * 9, pane(FRAME[0]));
            inventory.setItem(row * 9 + 8, pane(FRAME[8]));
        }
    }

    private void put(RadahnFestival plugin, int slot, ItemStack item, String key, TagResolver tags, String action) {
        item.editMeta(meta -> {
            meta.displayName(noItalic(plugin.messages().get(key + ".name", tags)));
            List<Component> lore = plugin.messages().lines(key + ".lore", tags).stream().map(FestivalMenu::noItalic).toList();
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.values());
        });
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
    }

    private static ItemStack item(Material type, boolean glint) {
        ItemStack item = new ItemStack(type);
        if (glint) item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    private static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static ItemStack pane(Material type) {
        ItemStack pane = new ItemStack(type);
        pane.editMeta(meta -> meta.setHideTooltip(true));
        return pane;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
