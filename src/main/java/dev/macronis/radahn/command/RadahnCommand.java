package dev.macronis.radahn.command;

import dev.macronis.radahn.menu.FestivalMenu;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.Component;
import dev.macronis.radahn.storage.ProfileRepository;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.keys.KeyService;
import dev.macronis.radahn.session.Role;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.logging.Level;

import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

/**
 * /radahn. Player bits first, admin bits under radahn.admin.
 */
@SuppressWarnings("UnstableApiUsage")
public final class RadahnCommand {

    private static final String ADMIN = "radahn.admin";

    private final RadahnFestival plugin;
    private final ArenaCommands arenaCommands;

    public RadahnCommand(RadahnFestival plugin) {
        this.plugin = plugin;
        this.arenaCommands = new ArenaCommands(plugin);
    }

    public LiteralCommandNode<CommandSourceStack> build() {
        var root = literal("radahn")
                .executes(this::menu)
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
                .then(literal("watch")
                        .requires(perm("radahn.watch"))
                        .executes(ctx -> watch(ctx, null))
                        .then(argument("arena", StringArgumentType.word())
                                .suggests(arenaCommands.arenaNames())
                                .executes(ctx -> watch(ctx, StringArgumentType.getString(ctx, "arena")))))
                .then(literal("leave").executes(this::leave))
                .then(literal("stats")
                        .requires(perm("radahn.stats"))
                        .executes(ctx -> stats(ctx, null))
                        .then(argument("player", StringArgumentType.word())
                                .suggests(onlinePlayers())
                                .executes(ctx -> stats(ctx, StringArgumentType.getString(ctx, "player")))))
                .then(literal("top")
                        .requires(perm("radahn.stats"))
                        .executes(this::top))
                .then(literal("join")
                        .requires(perm("radahn.play"))
                        .executes(this::join))
                .then(literal("start")
                        .requires(perm(ADMIN))
                        .executes(ctx -> start(ctx, null))
                        .then(argument("arena", StringArgumentType.word())
                                .suggests(arenaCommands.arenaNames())
                                .executes(ctx -> start(ctx, StringArgumentType.getString(ctx, "arena")))))
                .then(literal("stop")
                        .requires(perm(ADMIN))
                        .executes(this::stop))
                .then(literal("ban")
                        .requires(perm(ADMIN))
                        .then(argument("player", StringArgumentType.word())
                                .suggests(onlinePlayers())
                                .executes(ctx -> ban(ctx, null))
                                .then(argument("reason", StringArgumentType.greedyString())
                                        .executes(ctx -> ban(ctx, StringArgumentType.getString(ctx, "reason"))))))
                .then(literal("unban")
                        .requires(perm(ADMIN))
                        .then(argument("player", StringArgumentType.word())
                                .executes(this::unban)))
                .then(literal("reload")
                        .requires(perm(ADMIN))
                        .executes(this::reload));
        arenaCommands.attach(root);
        new TestCommands(plugin).attach(root);
        return root.build();
    }

    /** Plain /leave, the one command people in the festival can always use. */
    public LiteralCommandNode<CommandSourceStack> buildLeave() {
        return literal("leave").executes(this::leave).build();
    }

    private int watch(CommandContext<CommandSourceStack> ctx, String arenaName) {
        Player player = player(ctx);
        if (player == null) return 0;

        Arena arena = arenaName != null
                ? plugin.arenas().get(arenaName).orElse(null)
                : pickWatchArena();
        if (arena == null) {
            plugin.messages().send(player, "watch.no-arena");
            return 0;
        }

        plugin.tasks().entity(player, () -> {
            switch (plugin.spectators().watch(player, arena)) {
                case OK -> plugin.messages().send(player, "watch.joined", Placeholder.unparsed("arena", arena.name()));
                case ALREADY_IN -> plugin.messages().send(player, "watch.already");
                case NO_STANDS -> plugin.messages().send(player, "watch.no-stands");
                case BANNED -> plugin.messages().send(player, "watch.banned");
                case NOT_LIVE -> plugin.messages().send(player, "watch.not-live");
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private Arena pickWatchArena() {
        // an arena that's mid-festival is the obvious one to watch, otherwise any with stands
        Arena fallback = null;
        for (Arena a : plugin.arenas().all()) {
            if (a.stands() == null || a.standSpawns().isEmpty()) continue;
            if (a.status() == Arena.Status.IN_USE) return a;
            if (fallback == null) fallback = a;
        }
        return fallback;
    }

    private int leave(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        if (player == null) return 0;

        if (plugin.festivals().leaveQueue(player.getUniqueId())) {
            plugin.messages().send(player, "festival.left-queue");
            return Command.SINGLE_SUCCESS;
        }
        var entry = plugin.sessions().get(player);
        if (entry == null) {
            plugin.messages().send(player, "watch.not-in");
            return 0;
        }
        plugin.tasks().entity(player, () -> {
            if (entry.role() == Role.FIGHTER) plugin.festivals().forfeit(player);
            else plugin.spectators().leave(player);
        });
        return Command.SINGLE_SUCCESS;
    }

    private int stats(CommandContext<CommandSourceStack> ctx, String name) {
        CommandSender sender = ctx.getSource().getSender();
        if (name == null) {
            if (!(sender instanceof Player self)) {
                plugin.messages().send(sender, "players-only");
                return 0;
            }
            name = self.getName();
        }
        String who = name;
        plugin.profiles().lookup(who).thenAccept(found -> {
            if (found.isEmpty()) {
                plugin.messages().send(sender, "stats.unknown", Placeholder.unparsed("player", who));
                return;
            }
            var p = found.get();
            String kd = p.deaths() == 0 ? String.valueOf(p.kills()) : String.format(Locale.ROOT, "%.2f", p.kills() / (double) p.deaths());
            plugin.messages().send(sender, "stats.self",
                    Placeholder.unparsed("player", p.name()),
                    Placeholder.unparsed("wins", String.valueOf(p.wins())),
                    Placeholder.unparsed("kills", String.valueOf(p.kills())),
                    Placeholder.unparsed("deaths", String.valueOf(p.deaths())),
                    Placeholder.unparsed("kd", kd),
                    Placeholder.unparsed("played", String.valueOf(p.played())),
                    Placeholder.unparsed("keys", String.valueOf(p.keys())));
        });
        return Command.SINGLE_SUCCESS;
    }

    // a leaderboard doesn't need to be fresher than a minute, keeps people from spamming the db
    private volatile List<ProfileRepository.TopEntry> topCache = List.of();
    private volatile long topAt;

    private int top(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        if (System.currentTimeMillis() - topAt < 60_000) {
            showTop(sender, topCache);
            return Command.SINGLE_SUCCESS;
        }
        plugin.tasks().io(() -> {
            try {
                return plugin.profiles().repository().top(10);
            } catch (SQLException e) {
                plugin.getLogger().warning("Couldn't load the leaderboard: " + e.getMessage());
                return topCache;
            }
        }).thenAccept(list -> {
            topCache = list;
            topAt = System.currentTimeMillis();
            showTop(sender, list);
        });
        return Command.SINGLE_SUCCESS;
    }

    private void showTop(CommandSender sender, List<ProfileRepository.TopEntry> list) {
        if (list.stream().noneMatch(e -> e.wins() > 0 || e.kills() > 0)) {
            plugin.messages().send(sender, "stats.top-empty");
            return;
        }
        plugin.messages().send(sender, "stats.top-header");
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            plugin.messages().send(sender, "stats.top-line",
                    Placeholder.unparsed("place", String.valueOf(i + 1)),
                    Placeholder.component("head", Component.object(ObjectContents.playerHead(e.uuid()))),
                    Placeholder.unparsed("player", e.name()),
                    Placeholder.unparsed("wins", String.valueOf(e.wins())),
                    Placeholder.unparsed("kills", String.valueOf(e.kills())));
        }
    }

    private int join(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        if (player == null) return 0;
        plugin.tasks().entity(player, () -> {
            String key = switch (plugin.festivals().join(player)) {
                case OK -> "festival.joined";
                case NOT_OPEN -> "festival.not-open";
                case ALREADY_IN -> "festival.already-in";
                case FULL -> "festival.queue-full";
                case NO_KEY -> "festival.no-key";
                case BANNED -> "watch.banned";
                case LOADING -> "keys.loading";
            };
            plugin.messages().send(player, key);
        });
        return Command.SINGLE_SUCCESS;
    }

    private int start(CommandContext<CommandSourceStack> ctx, String arena) {
        var sender = ctx.getSource().getSender();
        String key = switch (plugin.festivals().start(arena)) {
            case OK -> "festival.admin-started";
            case ALREADY_RUNNING -> "festival.already-running";
            case NO_ARENA -> "festival.no-arena";
            case ARENA_BUSY -> "festival.arena-busy";
            case ARENA_UNPLAYABLE -> "festival.arena-unplayable";
        };
        plugin.messages().send(sender, key, Placeholder.unparsed("arena", arena == null ? "" : arena));
        return Command.SINGLE_SUCCESS;
    }

    private int ban(CommandContext<CommandSourceStack> ctx, String reason) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        setBan(name, true, reason).thenAccept(found -> {
            var who = Placeholder.unparsed("player", name);
            if (!found) {
                plugin.messages().send(sender, "ban.unknown", who);
                return;
            }
            plugin.messages().send(sender, "ban.banned", who);
            Player target = plugin.getServer().getPlayerExact(name);
            if (target != null) {
                plugin.tasks().entity(target, () -> {
                    plugin.festivals().banish(target);
                    plugin.messages().send(target, "ban.you", Placeholder.unparsed("reason", reason == null ? "-" : reason));
                });
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private int unban(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        setBan(name, false, null).thenAccept(found ->
                plugin.messages().send(sender, found ? "ban.unbanned" : "ban.unknown", Placeholder.unparsed("player", name)));
        return Command.SINGLE_SUCCESS;
    }

    /** Online profile if we have it, otherwise straight to the database. */
    private CompletableFuture<Boolean> setBan(String name, boolean banned, String reason) {
        return plugin.profiles().lookup(name).thenApply(found -> {
            if (found.isEmpty()) return false;
            var uuid = found.get().uuid();
            boolean online = plugin.profiles().editOnline(uuid, p -> {
                if (banned) p.ban(reason);
                else p.unban();
                return true;
            }).isPresent();
            if (online) return true;
            try {
                return plugin.profiles().repository().setBanOffline(uuid, banned, reason);
            } catch (SQLException e) {
                plugin.getLogger().warning("Couldn't save ban for " + name + ": " + e.getMessage());
                return false;
            }
        });
    }

    private int stop(CommandContext<CommandSourceStack> ctx) {
        boolean stopped = plugin.festivals().stop();
        plugin.messages().send(ctx.getSource().getSender(), stopped ? "festival.admin-stopped" : "festival.nothing-running");
        return Command.SINGLE_SUCCESS;
    }

    // --- player ------------------------------------------------------------

    private int menu(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player player)) return help(ctx);
        plugin.tasks().entity(player, () -> FestivalMenu.open(plugin, player));
        return Command.SINGLE_SUCCESS;
    }

    private int help(CommandContext<CommandSourceStack> ctx) {
        plugin.messages().send(ctx.getSource().getSender(), "help");
        return Command.SINGLE_SUCCESS;
    }

    private int keys(CommandContext<CommandSourceStack> ctx) {
        Player player = player(ctx);
        if (player == null) return 0;

        plugin.tasks().entity(player, () -> {
            var profile = plugin.profiles().get(player);
            if (profile == null) {
                plugin.messages().send(player, "keys.loading");
                return;
            }
            plugin.messages().send(player, "keys.balance", Placeholder.unparsed("keys", String.valueOf(profile.keys())));
        });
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
                            .then(argument("amount", IntegerArgumentType.integer(min, 1_000_000))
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
        CommandSender sender = ctx.getSource().getSender();
        plugin.reloadSettingsAsync().whenComplete((ok, error) -> {
            if (error != null) plugin.getLogger().log(Level.WARNING, "Reload failed", error);
            String key = error == null ? "reloaded" : "reload-failed";
            Runnable reply = () -> plugin.messages().send(sender, key);
            if (sender instanceof Player p) plugin.tasks().entity(p, reply);
            else plugin.tasks().global(reply);
        });
        return Command.SINGLE_SUCCESS;
    }

    // --- helpers -----------------------------------------------------------

    private Player player(CommandContext<CommandSourceStack> ctx) {
        return player(plugin, ctx);
    }

    static Player player(RadahnFestival plugin, CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getExecutor() instanceof Player p) return p;
        plugin.messages().send(ctx.getSource().getSender(), "players-only");
        return null;
    }

    static Predicate<CommandSourceStack> admin() {
        return perm(ADMIN);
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
        var command = new RadahnCommand(plugin);
        var node = command.build();
        var leave = command.buildLeave();
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(node, "The Festival of Radahn", List.of("festival"));
            event.registrar().register(leave, "Leave the festival");
        });
    }
}
