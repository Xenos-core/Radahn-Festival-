package dev.macronis.radahn.festival.cinematic;

import dev.macronis.radahn.RadahnFestival;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * "Collecting the sworn" with every name being written in letter by letter,
 * in sign-up order. Runs on the global thread and only pushes titles.
 */
public final class Signing {

    private static final Title.Times HOLD = Title.Times.times(Duration.ZERO, Duration.ofMillis(600), Duration.ofMillis(250));
    private static final int PAUSE = 6;

    private final RadahnFestival plugin;

    public Signing(RadahnFestival plugin) {
        this.plugin = plugin;
    }

    /**
     * @param viewers who sees it, re-read every frame since people can drop out
     * @param done runs on the global thread once the last name is written
     */
    public ScheduledTask play(List<String> names, Supplier<Collection<UUID>> viewers, Runnable done) {
        // big festivals write faster so 20 names don't drag on
        int speed = names.size() > 10 ? 2 : 1;
        int[] name = {0}, chars = {0}, pause = {0}, outro = {0};

        return plugin.tasks().globalTimer(1, 1, task -> {
            if (name[0] >= names.size()) {
                if (outro[0]++ == 0) {
                    show(viewers.get(), plugin.messages().get("cinematic.signed-title"),
                            plugin.messages().get("cinematic.signed-subtitle",
                                    Placeholder.unparsed("count", String.valueOf(names.size()))), Sound.BLOCK_BEACON_POWER_SELECT, 0.8f);
                }
                if (outro[0] > 30) {
                    task.cancel();
                    done.run();
                }
                return;
            }

            String current = names.get(name[0]);
            if (chars[0] >= current.length()) {
                if (pause[0]++ < PAUSE) return;
                pause[0] = 0;
                chars[0] = 0;
                name[0]++;
                return;
            }

            chars[0] = Math.min(current.length(), chars[0] + speed);
            boolean finished = chars[0] == current.length();
            Component sub = plugin.messages().get(finished ? "cinematic.signing-done" : "cinematic.signing-typing",
                    Placeholder.unparsed("name", current.substring(0, chars[0])),
                    Placeholder.unparsed("n", String.valueOf(name[0] + 1)),
                    Placeholder.unparsed("total", String.valueOf(names.size())));
            show(viewers.get(), plugin.messages().get("cinematic.signing-title"), sub,
                    finished ? Sound.BLOCK_AMETHYST_BLOCK_CHIME : Sound.BLOCK_NOTE_BLOCK_HAT, finished ? 1f : 0.2f);
        });
    }

    private void show(Collection<UUID> viewers, Component title, Component sub, Sound sound, float volume) {
        Title t = Title.title(title, sub, HOLD);
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            plugin.tasks().entity(p, () -> {
                p.showTitle(t);
                p.playSound(p, sound, volume, 1.2f);
            });
        }
    }
}
