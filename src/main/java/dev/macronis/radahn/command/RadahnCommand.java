package dev.macronis.radahn.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.keys.KeyService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

/**
 * /radahn. Player bits first, admin bits under radahn.admin.
 */
@SuppressWarnings("UnstableApiUsage")
public final class RadahnCommand {

    private static final String ADMIN = "radahn.admin";

    private final RadahnFestival plugin;

    public RadahnCommand(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    public LiteralCommandNode<CommandSourceStack> build() {
        return literal("radahn")
                .executes(this::help)
                .then(literal("help").executes(this::help))
                .then(literal("keys")
                        .requires(perm("radahn.keys"))
                        .executes(this::keys))
                .then(literal("buykey")
                        .requires(perm("radahn.keys"))
                        .executes(ctx -> buyKeys(ctx, 1))
                        .then(argument("amount", IntegerArgumentType.integer(1, 64))
                                .executes(ctx -> buyKeys(ctx, IntegerArgumentType.getInteger(ctx, "amount")))))
                .then(adminKeys())
                .then(literal("reload")
                        .requires(perm(ADMIN))
                        .executes(this::reload))
                .build();
    }

    // --- player ------------------------------------------------------------

    private int help(CommandContext<CommandSourceStack> ctx) {
        plugin.messages().send(ctx.getSource().getSender(), "help");
        return Command.SINGLE_SUCCESS;
    }

    private int keys(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        if (player == null) return 0;

        var profile = plugin.profiles().get(player);
        if (profile == null) {
            plugin.messages().send(player, "keys.loading");
            return 0;
        }
        plugin.messages().send(player, "keys.balance", Placeholder.unparsed("keys", String.valueOf(profile.keys())));
        return Command.SINGLE_SUCCESS;
    }

    private int buyKeys(CommandContext<CommandSourceStack> ctx, int amount) {
        Player player = player(ctx);
        if (player == null) return 0;

        // economy calls belong on the player's own region thread
        plugin.tasks().entity(player, () -> {
            var keys = plugin.keys();
            var price = Placeholder.unparsed("price", keys.formatMoney(keys.price(amount)));
            switch (keys.buy(player, amount)) {
                case OK -> plugin.messages().send(player, "keys.bought",
                        Placeholder.unparsed("amount", String.valueOf(amount)), price,
                        Placeholder.unparsed("keys", String.valueOf(keys.keys(player))));
                case NOT_ENOUGH_MONEY -> plugin.messages().send(player, "keys.not-enough-money", price);
                case DISABLED -> plugin.messages().send(player, "keys.buying-disabled");
                case NO_ECONOMY -> plugin.messages().send(player, "keys.no-economy");
                case FAILED -> plugin.messages().send(player, "keys.failed");
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    // --- admin -------------------------------------------------------------

    private LiteralArgumentBuilder<CommandSourceStack> adminKeys() {
        var root = literal("key").requires(perm(ADMIN));
        for (KeyService.Edit edit : KeyService.Edit.values()) {
            int min = edit == KeyService.Edit.SET ? 0 : 1;
            root.then(literal(edit.name().toLowerCase(Locale.ROOT))
                    .then(argument("player", StringArgumentType.word())
                            .suggests(onlinePlayers())
                            .then(argument("amount", IntegerArgumentType.integer(min))
                                    .executes(ctx -> editKeys(ctx, edit)))));
        }
        return root;
    }

    private int editKeys(CommandContext<CommandSourceStack> ctx, KeyService.Edit edit) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");

        plugin.keys().edit(name, edit, amount).thenAccept(result -> {
            var who = Placeholder.unparsed("player", name);
            if (result < 0) {
                plugin.messages().send(sender, "keys.unknown-player", who);
            } else {
                plugin.messages().send(sender, "keys.admin-edited", who,
                        Placeholder.unparsed("keys", String.valueOf(result)));
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private int reload(CommandContext<CommandSourceStack> ctx) {
        plugin.reloadSettings();
        plugin.messages().send(ctx.getSource().getSender(), "reloaded");
        return Command.SINGLE_SUCCESS;
    }

    // --- helpers -----------------------------------------------------------

    private Player player(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getExecutor() instanceof Player p) return p;
        plugin.messages().send(ctx.getSource().getSender(), "players-only");
        return null;
    }

    private static Predicate<CommandSourceStack> perm(String node) {
        return src -> src.getSender().hasPermission(node);
    }

    private SuggestionProvider<CommandSourceStack> onlinePlayers() {
        return (ctx, builder) -> {
            String typed = builder.getRemainingLowerCase();
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                    builder.suggest(p.getName());
                }
            }
            return builder.buildFuture();
        };
    }

    public static void register(RadahnFestival plugin) {
        var node = new RadahnCommand(plugin).build();
        plugin.getLifecycleManager().registerEventHandler(
                LifecycleEvents.COMMANDS,
                event -> event.registrar().register(node, "The Festival of Radahn", List.of("festival")));
    }
}
