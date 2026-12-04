package dev.macronis.radahn.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.regen.RegenService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

/**
 * Everything under /radahn arena, plus wand/pos1/pos2/admin. All admin only.
 */
@SuppressWarnings("UnstableApiUsage")
final class ArenaCommands {

    private final RadahnFestival plugin;

    ArenaCommands(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("wand").requires(RadahnCommand.admin()).executes(this::wand));
        root.then(literal("pos1").requires(RadahnCommand.admin()).executes(ctx -> corner(ctx, 1)));
        root.then(literal("pos2").requires(RadahnCommand.admin()).executes(ctx -> corner(ctx, 2)));
        root.then(literal("admin").requires(RadahnCommand.admin()).executes(this::adminMode));

        var arena = literal("arena").requires(RadahnCommand.admin());
        arena.then(literal("list").executes(this::list));
        arena.then(literal("create").then(argument("name", StringArgumentType.word()).executes(this::create)));
        arena.then(named("delete", (p, a) -> {
            if (a.status() != Arena.Status.READY) {
                msg(p, "arena.busy", a);
                return;
            }
            plugin.arenas().delete(a.name());
            plugin.regen().forget(a);
            msg(p, "arena.deleted", a);
        }));
        arena.then(named("info", this::info));
        arena.then(named("tp", (p, a) -> {
            World world = a.world() == null ? null : plugin.getServer().getWorld(a.world());
            if (world == null) return;
            p.teleportAsync(a.zone().centerIn(world), PlayerTeleportEvent.TeleportCause.COMMAND);
        }));
        arena.then(named("snapshot", this::snapshot));
        arena.then(named("reset", this::reset));
        arena.then(named("setzone", (p, a) -> withSelection(p, box -> {
            a.zone(box);
            // old snapshot no longer covers the right blocks
            if (a.snapshotted()) {
                a.snapshotted(false);
                plugin.regen().forget(a);
                msg(p, "arena.snapshot-cleared", a);
            }
            plugin.arenas().save();
            msg(p, "arena.zone-set", a, size(box));
        })));
        arena.then(named("noleave", (p, a) -> withSelection(p, box -> {
            if (a.zone() != null && !a.zone().encloses(box)) {
                msg(p, "arena.noleave-outside", a);
                return;
            }
            a.noLeave(box);
            plugin.arenas().save();
            msg(p, "arena.noleave-set", a, size(box));
        })));
        arena.then(named("stands", (p, a) -> withSelection(p, box -> {
            if (a.zone() != null && !a.zone().encloses(box)) {
                msg(p, "arena.stands-outside", a);
                return;
            }
            if (a.noLeave() != null && box.intersects(a.noLeave())) {
                msg(p, "arena.stands-in-pit", a);
                return;
            }
            a.stands(box);
            plugin.arenas().save();
            msg(p, "arena.stands-set", a, size(box));
        })));
        arena.then(named("addspawn", (p, a) -> {
            if (!inZone(p, a)) return;
            a.spawns().add(Spot.of(p.getLocation()));
            plugin.arenas().save();
            msg(p, "arena.spawn-added", a, Placeholder.unparsed("count", String.valueOf(a.spawns().size())),
                    Placeholder.unparsed("max", String.valueOf(plugin.settings().festival().maxPlayers())));
        }));
        arena.then(named("removespawn", (p, a) -> removeNearest(p, a, a.spawns(), "arena.spawn-removed")));
        arena.then(named("clearspawns", (p, a) -> {
            a.spawns().clear();
            plugin.arenas().save();
            msg(p, "arena.spawns-cleared", a);
        }));
        arena.then(named("addstandspawn", (p, a) -> {
            if (a.stands() == null || !a.stands().contains(p.getLocation())) {
                msg(p, "arena.not-in-stands", a);
                return;
            }
            a.standSpawns().add(Spot.of(p.getLocation()));
            plugin.arenas().save();
            msg(p, "arena.standspawn-added", a, Placeholder.unparsed("count", String.valueOf(a.standSpawns().size())));
        }));
        arena.then(named("removestandspawn", (p, a) -> removeNearest(p, a, a.standSpawns(), "arena.standspawn-removed")));

        root.then(arena);
    }

    // --- handlers ----------------------------------------------------------

    private int wand(CommandContext<CommandSourceStack> ctx) {
        Player p = RadahnCommand.player(plugin, ctx);
        if (p == null) return 0;
        p.getInventory().addItem(plugin.setup().wand());
        plugin.messages().send(p, "wand.given");
        return Command.SINGLE_SUCCESS;
    }

    private int corner(CommandContext<CommandSourceStack> ctx, int which) {
        Player p = RadahnCommand.player(plugin, ctx);
        if (p == null) return 0;
        plugin.setup().setCorner(p, which, p.getLocation());
        return Command.SINGLE_SUCCESS;
    }

    private int adminMode(CommandContext<CommandSourceStack> ctx) {
        Player p = RadahnCommand.player(plugin, ctx);
        if (p == null) return 0;
        boolean on = plugin.outlines().toggle(p);
        plugin.messages().send(p, on ? "admin.on" : "admin.off");
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        var sender = ctx.getSource().getSender();
        if (plugin.arenas().all().isEmpty()) {
            plugin.messages().send(sender, "arena.none");
            return Command.SINGLE_SUCCESS;
        }
        int min = plugin.settings().festival().minPlayers();
        for (Arena a : plugin.arenas().all()) {
            plugin.messages().send(sender, a.playable(min) ? "arena.list-ready" : "arena.list-unready",
                    Placeholder.unparsed("arena", a.name()),
                    Placeholder.unparsed("status", a.status().name().toLowerCase(Locale.ROOT)));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int create(CommandContext<CommandSourceStack> ctx) {
        Player p = RadahnCommand.player(plugin, ctx);
        if (p == null) return 0;
        String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
        if (plugin.arenas().get(name).isPresent()) {
            plugin.messages().send(p, "arena.exists", Placeholder.unparsed("arena", name));
            return 0;
        }
        withSelection(p, box -> {
            Arena a = plugin.arenas().create(name, box);
            msg(p, "arena.created", a, size(box));
        });
        return Command.SINGLE_SUCCESS;
    }

    private void snapshot(Player p, Arena a) {
        if (a.zone() == null) {
            msg(p, "arena.no-zone", a);
            return;
        }
        msg(p, "regen.snapshot-start", a, Placeholder.unparsed("chunks",
                String.valueOf((a.zone().maxChunkX() - a.zone().minChunkX() + 1) * (a.zone().maxChunkZ() - a.zone().minChunkZ() + 1))));
        long started = System.currentTimeMillis();
        plugin.regen().snapshot(a, pct -> msg(p, "regen.progress", a, Placeholder.unparsed("percent", String.valueOf(pct))))
                .thenAccept(result -> report(p, a, result, "regen.snapshot-done", started));
    }

    private void reset(Player p, Arena a) {
        if (a.status() == Arena.Status.IN_USE) {
            msg(p, "arena.busy", a);
            return;
        }
        msg(p, "regen.reset-start", a);
        long started = System.currentTimeMillis();
        plugin.regen().restore(a, pct -> msg(p, "regen.progress", a, Placeholder.unparsed("percent", String.valueOf(pct))))
                .thenAccept(result -> report(p, a, result, "regen.reset-done", started));
    }

    private void report(Player p, Arena a, RegenService.Result result, String okKey, long started) {
        switch (result) {
            case OK -> msg(p, okKey, a, Placeholder.unparsed("seconds",
                    String.format(Locale.ROOT, "%.1f", (System.currentTimeMillis() - started) / 1000.0)));
            case BUSY -> msg(p, "arena.busy", a);
            case NO_ZONE -> msg(p, "arena.no-zone", a);
            case NO_SNAPSHOT -> msg(p, "regen.no-snapshot", a);
            case WORLD_MISSING -> msg(p, "regen.no-world", a);
            case FAILED -> msg(p, "regen.failed", a);
        }
    }

    private void info(Player p, Arena a) {
        int min = plugin.settings().festival().minPlayers();
        List<String> problems = a.problems(min);
        msg(p, "arena.info", a,
                Placeholder.unparsed("world", String.valueOf(a.world())),
                Placeholder.unparsed("zone", a.zone() == null ? "-" : a.zone().sizeX() + "x" + a.zone().sizeY() + "x" + a.zone().sizeZ()),
                Placeholder.unparsed("noleave", a.noLeave() == null ? "-" : a.noLeave().sizeX() + "x" + a.noLeave().sizeY() + "x" + a.noLeave().sizeZ()),
                Placeholder.unparsed("spawns", String.valueOf(a.spawns().size())),
                Placeholder.unparsed("stands", a.stands() == null ? "-" : a.stands().sizeX() + "x" + a.stands().sizeY() + "x" + a.stands().sizeZ()),
                Placeholder.unparsed("standspawns", String.valueOf(a.standSpawns().size())),
                Placeholder.unparsed("status", a.status().name().toLowerCase(Locale.ROOT)),
                Placeholder.unparsed("problems", problems.isEmpty() ? "none, good to go" : String.join(", ", problems)));
    }

    // --- helpers -----------------------------------------------------------

    /** /radahn arena &lt;sub&gt; &lt;name&gt; for a player, with the arena already looked up. */
    private ArgumentBuilder<CommandSourceStack, ?> named(String sub, BiConsumer<Player, Arena> action) {
        return literal(sub).then(argument("name", StringArgumentType.word())
                .suggests(arenaNames())
                .executes(ctx -> {
                    Player p = RadahnCommand.player(plugin, ctx);
                    if (p == null) return 0;
                    String name = StringArgumentType.getString(ctx, "name");
                    var arena = plugin.arenas().get(name);
                    if (arena.isEmpty()) {
                        plugin.messages().send(p, "arena.unknown", Placeholder.unparsed("arena", name));
                        return 0;
                    }
                    action.accept(p, arena.get());
                    return Command.SINGLE_SUCCESS;
                }));
    }

    SuggestionProvider<CommandSourceStack> arenaNames() {
        return (ctx, builder) -> {
            String typed = builder.getRemainingLowerCase();
            for (Arena a : plugin.arenas().all()) {
                if (a.name().startsWith(typed)) builder.suggest(a.name());
            }
            return builder.buildFuture();
        };
    }

    private void withSelection(Player p, Consumer<Cuboid> then) {
        var sel = plugin.setup().selection(p);
        if (!sel.complete()) {
            plugin.messages().send(p, "wand.incomplete");
            return;
        }
        then.accept(Cuboid.of(sel.first(), sel.second()));
    }

    private boolean inZone(Player p, Arena a) {
        if (a.zone() != null && a.zone().contains(p.getLocation())) return true;
        msg(p, "arena.not-inside", a);
        return false;
    }

    private void removeNearest(Player p, Arena a, List<Spot> spots, String key) {
        Spot nearest = null;
        double best = 9; // within 3 blocks
        for (Spot s : spots) {
            if (!s.world().equals(p.getWorld().getName())) continue;
            double d = s.distanceSquared(p.getLocation());
            if (d < best) {
                best = d;
                nearest = s;
            }
        }
        if (nearest == null) {
            msg(p, "arena.nothing-near", a);
            return;
        }
        spots.remove(nearest);
        plugin.arenas().save();
        msg(p, key, a, Placeholder.unparsed("count", String.valueOf(spots.size())));
    }

    private static TagResolver size(Cuboid box) {
        return Placeholder.unparsed("size", box.sizeX() + "x" + box.sizeY() + "x" + box.sizeZ());
    }

    private void msg(Player p, String key, Arena a, TagResolver... extra) {
        TagResolver[] all = new TagResolver[extra.length + 1];
        all[0] = Placeholder.unparsed("arena", a.name());
        System.arraycopy(extra, 0, all, 1, extra.length);
        plugin.messages().send(p, key, all);
    }
}
