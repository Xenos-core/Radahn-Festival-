package dev.macronis.radahn.command;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.macronis.radahn.RadahnFestival;
import dev.macronis.radahn.festival.FestivalService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static io.papermc.paper.command.brigadier.Commands.literal;

/**
 * /radahn test ... plays every cinematic on the admin alone, outside a festival.
 * Where an effect needs a body, a mannequin wearing your skin stands in.
 */
final class TestCommands {

    private final RadahnFestival plugin;

    TestCommands(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    void attach(LiteralArgumentBuilder<CommandSourceStack> root) {
        var test = literal("test").requires(RadahnCommand.admin());
        test.then(effect("skypull", this::skyPull));
        test.then(effect("signing", this::signing));
        test.then(effect("chains", this::chains));
        test.then(effect("sword", this::sword));
        test.then(effect("rip", this::rip));
        test.then(effect("ban", this::ban));
        test.then(effect("victory", this::victory));
        test.then(effect("all", this::all));
        root.then(test);
    }

    private LiteralArgumentBuilder<CommandSourceStack> effect(String name, Consumer<Player> run) {
        return literal(name).executes(ctx -> run(ctx, name, run));
    }

    private int run(CommandContext<CommandSourceStack> ctx, String name, Consumer<Player> run) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            ctx.getSource().getSender().sendMessage(Component.text("Players only."));
            return 0;
        }
        p.sendActionBar(Component.text("test: " + name));
        plugin.tasks().entity(p, () -> run.accept(p));
        return Command.SINGLE_SUCCESS;
    }

    private FestivalService fx() {
        return plugin.festivals();
    }

    // lifts you a few blocks and drops you back where you started
    private void skyPull(Player p) {
        Location home = p.getLocation();
        fx().pull().pull(p, home, plugin.getConfig().getInt("cinematics.lift-ticks", 40), () -> {});
    }

    private void signing(Player p) {
        List<String> names = List.of(p.getName(), "Malenia", "Godrick", "Rennala", "Morgott", "Rykard");
        UUID id = p.getUniqueId();
        fx().signing().play(names, () -> List.of(id), () -> {});
    }

    // chained up for 3 seconds, then the blast
    private void chains(Player p) {
        fx().chains().bind(p, plugin.getConfig().getInt("cinematics.chains", 4));
        p.playSound(p, Sound.BLOCK_CHAIN_PLACE, 1f, 0.6f);
        plugin.tasks().entityLater(p, 60, () -> fx().chains().blast(p));
    }

    private void sword(Player p) {
        Mannequin dummy = dummy(p);
        fx().deaths().sword(dummy.getLocation());
        plugin.tasks().entityLater(dummy, 80, dummy::remove);
    }

    // rip copies you, so you watch your own body get dragged under
    private void rip(Player p) {
        fx().deaths().rip(p);
        p.setVelocity(new Vector(0, 0.5, 0).add(p.getLocation().getDirection().multiply(-0.6)));
    }

    private void ban(Player p) {
        fx().ritual().play(p, () -> p.sendActionBar(Component.text("ritual done (no ban in test)")));
    }

    private void victory(Player p) {
        int seconds = 10;
        Component title = plugin.messages().get("festival.victory-title");
        Component sub = plugin.messages().get("festival.victory-subtitle", Placeholder.unparsed("time", seconds + "s"));
        p.showTitle(Title.title(title, sub));
        p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);

        BossBar bar = BossBar.bossBar(lootTitle(seconds), 1f, BossBar.Color.BLUE, BossBar.Overlay.NOTCHED_10);
        p.showBossBar(bar);
        int[] left = {seconds};
        plugin.tasks().entityTimer(p, 20, 20, task -> {
            left[0]--;
            bar.name(lootTitle(left[0]));
            bar.progress(Math.max(0f, left[0] / (float) seconds));
            if (left[0] > 0) return;
            task.cancel();
            p.hideBossBar(bar);
        });
    }

    // one after another, with room to breathe between them
    private void all(Player p) {
        Consumer<Player>[] steps = order();
        for (int i = 0; i < steps.length; i++) {
            Consumer<Player> step = steps[i];
            plugin.tasks().entityLater(p, 1 + i * 140L, () -> step.accept(p));
        }
    }

    @SuppressWarnings("unchecked")
    private Consumer<Player>[] order() {
        return new Consumer[]{
                (Consumer<Player>) this::skyPull, (Consumer<Player>) this::signing, (Consumer<Player>) this::chains,
                (Consumer<Player>) this::sword, (Consumer<Player>) this::rip, (Consumer<Player>) this::ban,
                (Consumer<Player>) this::victory};
    }

    private Component lootTitle(int left) {
        return plugin.messages().get("festival.loot-bar", Placeholder.unparsed("time", "0:" + (left < 10 ? "0" : "") + left));
    }

    /** A copy of you three blocks ahead, same skin and armor. */
    private Mannequin dummy(Player p) {
        Location at = p.getLocation();
        Vector ahead = at.getDirection().setY(0);
        if (ahead.lengthSquared() < 0.01) ahead = new Vector(0, 0, 1);
        at.add(ahead.normalize().multiply(3));
        at.setYaw(at.getYaw() + 180);
        at.setPitch(0);
        PlayerProfile profile = p.getPlayerProfile();
        return at.getWorld().spawn(at, Mannequin.class, m -> {
            m.setProfile(ResolvableProfile.resolvableProfile(profile));
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setImmovable(true);
            m.customName(p.name());
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack item = p.getInventory().getItem(slot);
                if (item != null) m.getEquipment().setItem(slot, item.clone());
            }
        });
    }
}
