package dev.macronis.radahn.config;

import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;

/**
 * The festival colours, read once from the palette section of messages.yml.
 * Text uses them as tags (&lt;primary&gt;, &lt;grad&gt;...), cinematics use them for dust and displays.
 */
public record Palette(TextColor primary, TextColor secondary, TextColor accent, TextColor soft,
                      TextColor text, TextColor muted, TextColor good, TextColor bad) {

    public static final Palette DEFAULT = new Palette(hex("#7DD3FC"), hex("#6366F1"), hex("#A5B4FC"), hex("#E0E7FF"),
            hex("#CBD5E1"), hex("#64748B"), hex("#5EEAD4"), hex("#FB7185"));

    static Palette read(ConfigurationSection s) {
        if (s == null) return DEFAULT;
        return new Palette(
                color(s, "primary", DEFAULT.primary), color(s, "secondary", DEFAULT.secondary),
                color(s, "accent", DEFAULT.accent), color(s, "soft", DEFAULT.soft),
                color(s, "text", DEFAULT.text), color(s, "muted", DEFAULT.muted),
                color(s, "good", DEFAULT.good), color(s, "bad", DEFAULT.bad));
    }

    TagResolver tags() {
        return TagResolver.resolver(
                Placeholder.styling("primary", primary), Placeholder.styling("secondary", secondary),
                Placeholder.styling("accent", accent), Placeholder.styling("soft", soft),
                Placeholder.styling("text", text), Placeholder.styling("muted", muted),
                Placeholder.styling("good", good), Placeholder.styling("bad", bad));
    }

    /** Raw &lt;grad&gt; becomes a real gradient tag before parsing. */
    String expandGradients(String raw) {
        if (raw.indexOf("grad") < 0) return raw;
        String fwd = "<gradient:" + primary.asHexString() + ":" + secondary.asHexString() + ">";
        String rev = "<gradient:" + secondary.asHexString() + ":" + primary.asHexString() + ">";
        String wide = "<gradient:" + primary.asHexString() + ":" + accent.asHexString() + ":" + secondary.asHexString() + ">";
        return raw.replace("<grad>", fwd).replace("</grad>", "</gradient>")
                .replace("<grad-r>", rev).replace("</grad-r>", "</gradient>")
                .replace("<grad-wide>", wide).replace("</grad-wide>", "</gradient>");
    }

    public Color bukkit(TextColor c) {
        return Color.fromRGB(c.value());
    }

    /** A colour along the gradient, 0 = primary, 1 = secondary. */
    public Color along(double t) {
        double k = Math.max(0, Math.min(1, t));
        int a = primary.value(), b = secondary.value();
        int r = (int) Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * k);
        int g = (int) Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * k);
        int bl = (int) Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * k);
        return Color.fromRGB(r, g, bl);
    }

    public Particle.DustOptions dust(TextColor c, float size) {
        return new Particle.DustOptions(bukkit(c), size);
    }

    public Particle.DustOptions dustAlong(double t, float size) {
        return new Particle.DustOptions(along(t), size);
    }

    /** Dust that fades from primary to secondary while it lives. */
    public Particle.DustTransition fade(float size) {
        return new Particle.DustTransition(bukkit(primary), bukkit(secondary), size);
    }

    private static TextColor color(ConfigurationSection s, String key, TextColor fallback) {
        TextColor c = TextColor.fromHexString(s.getString(key, ""));
        return c == null ? fallback : c;
    }

    private static TextColor hex(String hex) {
        return TextColor.fromHexString(hex);
    }
}
