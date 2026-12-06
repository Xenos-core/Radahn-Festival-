package dev.macronis.radahn.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.arena.Arena;
import dev.macronis.radahn.arena.Circle;
import dev.macronis.radahn.arena.Cuboid;
import dev.macronis.radahn.arena.Spot;
import dev.macronis.radahn.arena.Zone;
import dev.macronis.radahn.regen.RegenService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

/**
 * /radahn arena ... plus wand/pos1/pos2/admin. All admin only.
 * <pre>
 * create &lt;name&gt;                                 new arena in your world (takes your wand box as its zone if you have one)
 * circle &lt;name&gt; zone|noleave|stands &lt;radius&gt; [minY maxY]   a circle centred where you stand
 * cuboid &lt;name&gt; zone|noleave|stands            the box between your two corners
 * addspawn|removespawn|clearspawns &lt;name&gt;      entry points, where you stand
 * addstandspawn|removestandspawn &lt;name&gt;        spectator spawns, where you stand
 * block &lt;name&gt; add|remove|list              block in hand can't be broken or pearled through during a festival
 * snapshot|reset &lt;name&gt;                        save the clean copy / put it back
 * status &lt;name&gt;                                the setup checklist, also shown after every setup command
 * list | tp | delete &lt;name&gt;
 * </pre>
 */
@SuppressWarnings("UnstableApiUsage")
final class ArenaCommands {

    private static final List<String> PARTS = List.of("zone", "noleave", "stands");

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
        arena.then(mutating("delete", (p, a) -> {
            plugin.arenas().delete(a.name());
            plugin.regen().forget(a);
            ok(p, "arena.deleted", a);
        }));
        arena.then(named("status", this::status));
        arena.then(named("info", this::status));
        arena.then(named("tp", (p, a) -> {
            World world = a.world() == null ? null : plugin.getServer().getWorld(a.world());
            if (world == null || a.zone() == null) {
                fail(p, "arena.no-zone", a);
                return;
            }
            p.teleportAsync(a.zone().center().toLocation(world), PlayerTeleportEvent.TeleportCause.COMMAND);
        }));
        arena.then(named("snapshot", this::snapshot));
        arena.then(named("reset", this::reset));

        arena.then(literal("circle").then(arenaArg().then(partArg()
                .then(argument("radius", DoubleArgumentType.doubleArg(2, 256))
                        .executes(ctx -> circle(ctx, false))
                        .then(argument("minY", IntegerArgumentType.integer())
                                .then(argument("maxY", IntegerArgumentType.integer()).executes(ctx -> circle(ctx, true))))))));
        arena.then(literal("cuboid").then(arenaArg().then(partArg().executes(this::cuboid))));

        arena.then(mutating("addspawn", (p, a) -> {
            Zone fight = a.noLeave() != null ? a.noLeave() : a.zone();
            if (fight == null || !fight.contains(p.getLocation())) {
                fail(p, "arena.not-inside", a);
                return;
            }
            a.spawns().add(Spot.of(p.getLocation()));
            saved(p, a, "arena.spawn-added", Placeholder.unparsed("count", String.valueOf(a.spawns().size())),
                    Placeholder.unparsed("max", String.valueOf(plugin.settings().festival().maxPlayers())));
        }));
        arena.then(mutating("removespawn", (p, a) -> removeNearest(p, a, a.spawns(), "arena.spawn-removed")));
        arena.then(mutating("clearspawns", (p, a) -> {
            a.spawns().clear();
            saved(p, a, "arena.spawns-cleared");
        }));
        arena.then(mutating("addstandspawn", (p, a) -> {
            if (!a.inStands(p.getLocation())) {
                fail(p, "arena.not-in-stands", a);
                return;
            }
            a.standSpawns().add(Spot.of(p.getLocation()));
            saved(p, a, "arena.standspawn-added", Placeholder.unparsed("count", String.valueOf(a.standSpawns().size())));
        }));
        arena.then(mutating("removestandspawn", (p, a) -> removeNearest(p, a, a.standSpawns(), "arena.standspawn-removed")));

        arena.then(literal("block").then(arenaArg()
                .then(literal("add").executes(ctx -> sturdy(ctx, true)))
                .then(literal("remove").executes(ctx -> sturdy(ctx, false)))
                .then(literal("list").executes(this::sturdyList))));

        root.then(arena);
    }

    // --- shapes ------------------------------------------------------------

    private int circle(CommandContext<CommandSourceStack> ctx, boolean heights) {
        String name = StringArgumentType.getString(ctx, "name");
        String partArg = StringArgumentType.getString(ctx, "part");
        double radius = DoubleArgumentType.getDouble(ctx, "radius");
        int minY = heights ? IntegerArgumentType.getInteger(ctx, "minY") : 0;
        int maxY = heights ? IntegerArgumentType.getInteger(ctx, "maxY") : 0;
        return asPlayer(ctx, p -> {
            Arena a = arena(name, p);
            if (a == null) return;
            String part = part(partArg, p, a);
            if (part == null) return;

            Location at = p.getLocation();
            World w = at.getWorld();
            int min, max;
            if (heights) {
                min = minY;
                max = maxY;
                if (min >= max || min < w.getMinHeight() || max >= w.getMaxHeight()) {
                    fail(p, "arena.bad-height", a);
                    return;
                }
            } else {
                var setup = plugin.settings().setup();
                min = at.getBlockY() - setup.circleBelow();
                max = at.getBlockY() + setup.circleAbove();
                // inner parts fit the arena's height unless told otherwise
                Zone zone = a.zone();
                if (!part.equals("zone") && zone != null) {
                    min = Math.max(min, zone.minY());
                    max = Math.min(max, zone.maxY());
                }
                min = Math.max(min, w.getMinHeight());
                max = Math.min(max, w.getMaxHeight() - 1);
            }
            apply(p, a, part, Circle.at(at, radius, min, max));
        });
    }

    private int cuboid(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        String partArg = StringArgumentType.getString(ctx, "part");
        return asPlayer(ctx, p -> {
            Arena a = arena(name, p);
            if (a == null) return;
            String part = part(partArg, p, a);
            if (part == null) return;
            var sel = plugin.setup().selection(p);
            if (!sel.complete()) {
                fail(p, "wand.incomplete", a);
                return;
            }
            apply(p, a, part, Cuboid.of(sel.first(), sel.second()));
        });
    }

    /** Checks the new shape against the others, then sets it. */
    private void apply(Player p, Arena a, String part, Zone shape) {
        if (!ready(p, a)) return;
        TagResolver partName = partName(part);
        if (a.world() != null && !a.world().equals(shape.world())) {
            fail(p, "arena.wrong-world", a, Placeholder.unparsed("world", a.world()));
            return;
        }
        if (part.equals("zone")) {
            a.zone(shape);
            if (a.snapshotted()) {
                a.snapshotted(false);
                plugin.regen().forget(a);
                plugin.messages().send(p, "arena.snapshot-cleared", Placeholder.unparsed("arena", a.name()));
            }
        } else {
            if (a.zone() == null) {
                fail(p, "arena.no-world-zone", a, partName);
                return;
            }
            if (!a.zone().encloses(shape)) {
                fail(p, "arena.outside", a, partName);
                return;
            }
            // the stands may wrap around the pit (the pit is cut out of them), just not sit inside it
            Zone pit = part.equals("noleave") ? shape : a.noLeave();
            Zone stands = part.equals("stands") ? shape : a.stands();
            if (pit != null && stands != null && pit.encloses(stands)) {
                fail(p, "arena.stands-in-pit", a);
                return;
            }
            a.part(part, shape);
        }
        saved(p, a, "arena.zone-set", partName, shapeTag(shape));
    }

    // --- sturdy blocks ------------------------------------------------------

    private int sturdy(CommandContext<CommandSourceStack> ctx, boolean add) {
        String name = StringArgumentType.getString(ctx, "name");
        return asPlayer(ctx, p -> {
            Arena a = arena(name, p);
            if (a == null || !ready(p, a)) return;
            Material type = p.getInventory().getItemInMainHand().getType();
            if (type.isAir() || !type.isBlock()) {
                fail(p, "arena.block-hold", a);
                return;
            }
            TagResolver block = Placeholder.unparsed("block", type.getKey().getKey());
            if (add ? !a.sturdy().add(type) : !a.sturdy().remove(type)) {
                fail(p, add ? "arena.block-already" : "arena.block-missing", a, block);
                return;
            }
            plugin.arenas().save();
            ok(p, add ? "arena.block-added" : "arena.block-removed", a, block);
        });
    }

    private int sturdyList(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return asPlayer(ctx, p -> {
            Arena a = arena(name, p);
            if (a == null) return;
            String list = a.sturdy().stream().map(m -> m.getKey().getKey()).sorted().collect(Collectors.joining(", "));
            msg(p, "arena.block-list", a, Placeholder.unparsed("blocks", list.isEmpty() ? "-" : list));
        });
    }

    // --- handlers ----------------------------------------------------------

    private int wand(CommandContext<CommandSourceStack> ctx) {
        return asPlayer(ctx, p -> {
            p.getInventory().addItem(plugin.setup().wand());
            plugin.messages().send(p, "wand.given");
        });
    }

    private int corner(CommandContext<CommandSourceStack> ctx, int which) {
        return asPlayer(ctx, p -> {
            plugin.setup().setCorner(p, which, p.getLocation());
            plugin.outlines().flash(p);
        });
    }

    private int adminMode(CommandContext<CommandSourceStack> ctx) {
        return asPlayer(ctx, p -> {
            boolean on = plugin.outlines().toggle(p);
            plugin.messages().send(p, on ? "admin.on" : "admin.off");
        });
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        var sender = ctx.getSource().getSender();
        if (plugin.arenas().all().isEmpty()) {
            plugin.messages().send(sender, "arena.none");
            return Command.SINGLE_SUCCESS;
        }
        int min = plugin.settings().festival().minPlayers();
        plugin.messages().send(sender, "arena.list-header");
        for (Arena a : plugin.arenas().all()) {
            plugin.messages().send(sender, a.playable(min) ? "arena.list-ready" : "arena.list-unready",
                    Placeholder.unparsed("arena", a.name()),
                    Placeholder.unparsed("status", a.status().name().toLowerCase(Locale.ROOT)),
                    shapeTag(a.zone()));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int create(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
        return asPlayer(ctx, p -> {
            if (plugin.arenas().get(name).isPresent()) {
                plugin.messages().send(p, "arena.exists", Placeholder.unparsed("arena", name));
                sound(p, false);
                return;
            }
            Arena a = plugin.arenas().create(name, p.getWorld().getName());
            var sel = plugin.setup().selection(p);
            if (sel.complete() && sel.first().getWorld().equals(p.getWorld())) a.zone(Cuboid.of(sel.first(), sel.second()));
            saved(p, a, "arena.created", Placeholder.unparsed("world", p.getWorld().getName()));
        });
    }

    private void snapshot(Player p, Arena a) {
        if (a.zone() == null) {
            fail(p, "arena.no-zone", a);
            return;
        }
        Cuboid box = a.zone().bounds();
        msg(p, "regen.snapshot-start", a, Placeholder.unparsed("chunks",
                String.valueOf((box.maxChunkX() - box.minChunkX() + 1) * (box.maxChunkZ() - box.minChunkZ() + 1))));
        long started = System.currentTimeMillis();
        plugin.regen().snapshot(a, pct -> msg(p, "regen.progress", a, Placeholder.unparsed("percent", String.valueOf(pct))))
                .thenAccept(result -> report(p, a, result, "regen.snapshot-done", started));
    }

    private void reset(Player p, Arena a) {
        if (a.status() == Arena.Status.IN_USE) {
            fail(p, "arena.busy", a);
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
        if (result == RegenService.Result.OK && okKey.equals("regen.snapshot-done")) after(p, a);
    }

    // --- the checklist -----------------------------------------------------

    private record Step(String id, boolean done, Component detail, String command) {}

    private void status(Player p, Arena a) {
        String n = a.name();
        int min = plugin.settings().festival().minPlayers();
        int max = plugin.settings().festival().maxPlayers();
        var m = plugin.messages();

        List<Step> steps = new ArrayList<>();
        steps.add(zoneStep("zone", a.zone(), null, n));
        steps.add(zoneStep("noleave", a.noLeave(), problem(a.zone(), a.noLeave(), null), n));
        steps.add(zoneStep("stands", a.stands(), problem(a.zone(), a.stands(), a.noLeave()), n));
        steps.add(new Step("spawns", a.spawns().size() >= min, m.get("arena.status.details.spawns",
                Placeholder.unparsed("count", String.valueOf(a.spawns().size())),
                Placeholder.unparsed("min", String.valueOf(min)), Placeholder.unparsed("max", String.valueOf(max))),
                "/radahn arena addspawn " + n));
        steps.add(new Step("standspawns", !a.standSpawns().isEmpty(), m.get("arena.status.details.standspawns",
                Placeholder.unparsed("count", String.valueOf(a.standSpawns().size()))), "/radahn arena addstandspawn " + n));
        steps.add(new Step("snapshot", a.snapshotted(),
                m.get(a.snapshotted() ? "arena.status.details.snapshot-done" : "arena.status.details.snapshot-todo"),
                "/radahn arena snapshot " + n));

        TagResolver arenaTag = Placeholder.unparsed("arena", n);
        long done = steps.stream().filter(Step::done).count();
        p.sendMessage(m.get("arena.status.header", arenaTag,
                Placeholder.unparsed("done", String.valueOf(done)), Placeholder.unparsed("total", String.valueOf(steps.size()))));
        for (Step s : steps) {
            Component hover = m.get("arena.status.hover", Placeholder.unparsed("command", s.command));
            Component help = m.get("arena.status.help." + s.id, arenaTag);
            p.sendMessage(m.get(s.done ? "arena.status.line-done" : "arena.status.line-todo",
                            Placeholder.component("step", m.get("arena.status.steps." + s.id)),
                            Placeholder.component("detail", s.detail))
                    .clickEvent(ClickEvent.suggestCommand(s.command))
                    .hoverEvent(HoverEvent.showText(help.append(Component.newline()).append(hover))));
        }
        p.sendMessage(m.get("arena.status.status", arenaTag,
                Placeholder.unparsed("world", String.valueOf(a.world())),
                Placeholder.unparsed("status", a.status().name().toLowerCase(Locale.ROOT))));
        Step next = steps.stream().filter(s -> !s.done).findFirst().orElse(null);
        if (next == null) {
            List<String> problems = a.problems(min);
            if (problems.isEmpty()) {
                p.sendMessage(m.get("arena.status.ready", arenaTag));
            } else {
                for (String problem : problems) p.sendMessage(m.get("arena.status.line-todo",
                        Placeholder.unparsed("step", "!"), Placeholder.unparsed("detail", problem)));
            }
        } else {
            p.sendMessage(m.get("arena.status.next", Placeholder.unparsed("command", next.command))
                    .clickEvent(ClickEvent.suggestCommand(next.command)));
        }
    }

    private Step zoneStep(String id, Zone z, String problem, String arena) {
        var m = plugin.messages();
        String command = "/radahn arena circle " + arena + " " + id + " ";
        if (z == null) return new Step(id, false, m.get("arena.status.details.missing"), command);
        Component detail = m.get(shapeKey(z), shapeTags(z));
        if (problem != null) {
            detail = detail.append(Component.space()).append(m.get("arena.status.details." + problem));
        }
        return new Step(id, problem == null, detail, command);
    }

    /** What's wrong with an inner part, if anything: outside the zone, or swallowed by the pit. */
    private static String problem(Zone zone, Zone part, Zone pit) {
        if (part == null || zone == null) return null;
        if (!zone.encloses(part)) return "outside";
        if (pit != null && pit.encloses(part)) return "overlap";
        return null;
    }

    private void after(Player p, Arena a) {
        plugin.outlines().flash(p);
        if (plugin.settings().setup().statusAfter()) status(p, a);
    }

    // --- helpers -----------------------------------------------------------

    private RequiredArgumentBuilder<CommandSourceStack, String> arenaArg() {
        return argument("name", StringArgumentType.word()).suggests(arenaNames());
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> partArg() {
        return argument("part", StringArgumentType.word()).suggests((ctx, b) -> {
            for (String part : PARTS) if (part.startsWith(b.getRemainingLowerCase())) b.suggest(part);
            return b.buildFuture();
        });
    }

    private Arena arena(String name, Player p) {
        var arena = plugin.arenas().get(name);
        if (arena.isEmpty()) {
            plugin.messages().send(p, "arena.unknown", Placeholder.unparsed("arena", name));
            sound(p, false);
            return null;
        }
        return arena.get();
    }

    private String part(String raw, Player p, Arena a) {
        String part = raw.toLowerCase(Locale.ROOT);
        if (PARTS.contains(part)) return part;
        fail(p, "arena.unknown-part", a, Placeholder.unparsed("part", part));
        return null;
    }

    /** Setup can't change under a running festival or a reset. */
    private boolean ready(Player p, Arena a) {
        if (a.status() == Arena.Status.READY) return true;
        fail(p, "arena.busy", a);
        return false;
    }

    /** Runs {@code body} on the executing player's own thread, so /execute as works on Folia. */
    private int asPlayer(CommandContext<CommandSourceStack> ctx, Consumer<Player> body) {
        Player p = RadahnCommand.player(plugin, ctx);
        if (p == null) return 0;
        plugin.tasks().entity(p, () -> body.accept(p));
        return Command.SINGLE_SUCCESS;
    }

    /** /radahn arena &lt;sub&gt; &lt;name&gt; for a player, with the arena already looked up. */
    private ArgumentBuilder<CommandSourceStack, ?> named(String sub, BiConsumer<Player, Arena> action) {
        return literal(sub).then(arenaArg().executes(ctx -> {
            String name = StringArgumentType.getString(ctx, "name");
            return asPlayer(ctx, p -> {
                Arena a = arena(name, p);
                if (a != null) action.accept(p, a);
            });
        }));
    }

    /** Like {@link #named} but only while the arena is idle. */
    private ArgumentBuilder<CommandSourceStack, ?> mutating(String sub, BiConsumer<Player, Arena> action) {
        return named(sub, (p, a) -> {
            if (ready(p, a)) action.accept(p, a);
        });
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
            fail(p, "arena.nothing-near", a);
            return;
        }
        spots.remove(nearest);
        saved(p, a, key, Placeholder.unparsed("count", String.valueOf(spots.size())));
    }

    private TagResolver partName(String part) {
        return Placeholder.component("part", plugin.messages().get("arena.parts." + part));
    }

    private TagResolver shapeTag(Zone z) {
        return Placeholder.component("shape", z == null ? plugin.messages().get("arena.shape-none")
                : plugin.messages().get(shapeKey(z), shapeTags(z)));
    }

    private static String shapeKey(Zone z) {
        return z instanceof Circle ? "arena.shape-circle" : "arena.shape-cuboid";
    }

    private static TagResolver shapeTags(Zone z) {
        return switch (z) {
            case Cuboid c -> Placeholder.unparsed("size", c.sizeX() + "x" + c.sizeY() + "x" + c.sizeZ());
            case Circle c -> TagResolver.resolver(
                    Placeholder.unparsed("radius", String.format(Locale.ROOT, "%.1f", c.radius()).replace(".0", "")),
                    Placeholder.unparsed("min", String.valueOf(c.minY())),
                    Placeholder.unparsed("max", String.valueOf(c.maxY())));
        };
    }

    /** A setup change went through: save, confirm, show the arena and the checklist. */
    private void saved(Player p, Arena a, String key, TagResolver... extra) {
        plugin.arenas().save();
        msg(p, key, a, extra);
        sound(p, true);
        after(p, a);
    }

    private void ok(Player p, String key, Arena a, TagResolver... extra) {
        msg(p, key, a, extra);
        sound(p, true);
    }

    private void fail(Player p, String key, Arena a, TagResolver... extra) {
        msg(p, key, a, extra);
        sound(p, false);
    }

    private static void sound(Player p, boolean good) {
        if (good) p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
        else p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.6f);
    }

    private void msg(Player p, String key, Arena a, TagResolver... extra) {
        TagResolver[] all = new TagResolver[extra.length + 1];
        all[0] = Placeholder.unparsed("arena", a.name());
        System.arraycopy(extra, 0, all, 1, extra.length);
        plugin.messages().send(p, key, all);
    }
}
