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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * messages.yml, kept as raw MiniMessage strings. Parsing happens at send time because
 * nearly every message has a placeholder in it anyway.
 */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private static final Pattern SMALL_CAPS = Pattern.compile("<sc>(.*?)</sc>", Pattern.DOTALL);
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    private final Map<String, List<String>> lines;
    private final Palette palette;
    private final TagResolver base;

    private Messages(Map<String, List<String>> lines, String prefix, Palette palette) {
        this.lines = lines;
        this.palette = palette;
        this.base = TagResolver.resolver(palette.tags(), Placeholder.parsed("prefix", prefix));
    }

    public static Messages load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        YamlConfiguration defaults = bundled(plugin);

        // a new look ships as a new version: keep theirs as messages-old.yml and take the new one
        if (defaults != null && yaml.getInt("version", 1) < defaults.getInt("version", 1)) {
            File old = new File(plugin.getDataFolder(), "messages-old.yml");
            if (file.renameTo(old)) {
                plugin.saveResource("messages.yml", true);
                yaml = YamlConfiguration.loadConfiguration(file);
                plugin.getLogger().info("messages.yml was updated to the new style, your old one is messages-old.yml");
            }
        }
        // fill in anything missing from older files with the bundled defaults
        if (defaults != null) {
            yaml.setDefaults(defaults);
            yaml.options().copyDefaults(true);
        }

        Palette palette = Palette.read(yaml.getConfigurationSection("palette"));
        Map<String, List<String>> map = new HashMap<>();
        for (String key : yaml.getKeys(true)) {
            if (yaml.isConfigurationSection(key) || key.startsWith("palette.") || key.equals("version")) continue;
            List<String> raw = yaml.isList(key) ? yaml.getStringList(key) : List.of(yaml.getString(key, ""));
            map.put(key, raw.stream().map(line -> prepare(line, palette)).toList());
        }

        return new Messages(Map.copyOf(map), prepare(yaml.getString("prefix", ""), palette), palette);
    }

    private static YamlConfiguration bundled(JavaPlugin plugin) {
        var in = plugin.getResource("messages.yml");
        if (in == null) return null;
        try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (Exception e) {
            plugin.getLogger().warning("Couldn't read bundled messages.yml: " + e.getMessage());
            return null;
        }
    }

    private static String prepare(String raw, Palette palette) {
        return palette.expandGradients(smallCaps(raw));
    }

    /** &lt;sc&gt;Text&lt;/sc&gt; turns into small caps, leaving tags inside alone. */
    static String smallCaps(String raw) {
        if (!raw.contains("<sc>")) return raw;
        Matcher m = SMALL_CAPS.matcher(raw);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(toSmallCaps(m.group(1))));
        m.appendTail(out);
        return out.toString();
    }

    public static String toSmallCaps(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean tag = false;
        for (char c : text.toCharArray()) {
            if (c == '<') tag = true;
            if (!tag) {
                int i = LOWER.indexOf(Character.toLowerCase(c));
                out.append(i >= 0 ? CAPS.charAt(i) : c);
            } else {
                out.append(c);
            }
            if (c == '>') tag = false;
        }
        return out.toString();
    }

    public Palette palette() {
        return palette;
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
        return MM.deserialize(prepare(miniMessage, palette), resolver(placeholders));
    }

    /** The raw line, for things that build their own text frame by frame. */
    public String raw(String key) {
        List<String> raw = lines.get(key);
        return raw == null || raw.isEmpty() ? key : raw.getFirst();
    }

    private TagResolver resolver(TagResolver[] extra) {
        if (extra.length == 0) return base;
        return TagResolver.builder().resolver(base).resolvers(extra).build();
    }
}
