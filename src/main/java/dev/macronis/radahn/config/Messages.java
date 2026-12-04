package dev.macronis.radahn.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * messages.yml, kept as raw MiniMessage strings. Parsing happens at send time because
 * nearly every message has a placeholder in it anyway.
 */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Map<String, List<String>> lines;
    private final TagResolver prefix;

    private Messages(Map<String, List<String>> lines, String prefix) {
        this.lines = lines;
        this.prefix = Placeholder.parsed("prefix", prefix);
    }

    public static Messages load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

        // fill in anything missing from older files with the bundled defaults
        var bundled = plugin.getResource("messages.yml");
        if (bundled != null) {
            try (var reader = new InputStreamReader(bundled, StandardCharsets.UTF_8)) {
                yaml.setDefaults(YamlConfiguration.loadConfiguration(reader));
            } catch (Exception e) {
                plugin.getLogger().warning("Couldn't read bundled messages.yml: " + e.getMessage());
            }
        }

        Map<String, List<String>> map = new HashMap<>();
        for (String key : yaml.getKeys(true)) {
            if (yaml.isConfigurationSection(key)) continue;
            if (yaml.isList(key)) {
                map.put(key, List.copyOf(yaml.getStringList(key)));
            } else {
                map.put(key, List.of(yaml.getString(key, "")));
            }
        }

        return new Messages(Map.copyOf(map), yaml.getString("prefix", ""));
    }

    public Component get(String key, TagResolver... placeholders) {
        List<String> raw = lines.get(key);
        if (raw == null || raw.isEmpty()) {
            return Component.text(key);
        }
        TagResolver resolver = resolver(placeholders);
        if (raw.size() == 1) {
            return MM.deserialize(raw.getFirst(), resolver);
        }
        return Component.join(JoinConfiguration.newlines(),
                raw.stream().map(line -> MM.deserialize(line, resolver)).toList());
    }

    /** Every line of a message on its own, for item lore. */
    public List<Component> lines(String key, TagResolver... placeholders) {
        List<String> raw = lines.get(key);
        if (raw == null) return List.of(Component.text(key));
        TagResolver resolver = resolver(placeholders);
        return raw.stream().map(line -> MM.deserialize(line, resolver)).toList();
    }

    public void send(Audience to, String key, TagResolver... placeholders) {
        List<String> raw = lines.get(key);
        if (raw == null) {
            to.sendMessage(Component.text(key));
            return;
        }
        // an empty string in the file means "don't send this one"
        if (raw.size() == 1 && raw.getFirst().isEmpty()) return;
        to.sendMessage(get(key, placeholders));
    }

    public Component parse(String miniMessage, TagResolver... placeholders) {
        return MM.deserialize(miniMessage, resolver(placeholders));
    }

    private TagResolver resolver(TagResolver[] extra) {
        if (extra.length == 0) return prefix;
        return TagResolver.builder().resolver(prefix).resolvers(extra).build();
    }
}
