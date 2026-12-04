package dev.macronis.radahn.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Snapshot of config.yml. Built once on load/reload and never mutated, so it's safe
 * to read from any region thread without locking.
 */
public record FestivalConfig(
        Festival festival,
        Keys keys,
        Rewards rewards,
        Fighters fighters,
        Spectators spectators,
        int blocksPerTick,
        int regenParallelChunks,
        Storage storage,
        Cinematics cinematics,
        Setup setup
) {

    public record Cinematics(int liftTicks, int chains) {}

    /** Arena setup: how tall a circle is when no heights are given, and what shows after each command. */
    public record Setup(int circleBelow, int circleAbove, int flashSeconds, boolean statusAfter) {}


    public enum ArenaPick { ROTATION, RANDOM }

    public record Festival(int maxPlayers, int minPlayers, int matchmakingSeconds, int fullQueueSeconds,
                           int countdownSeconds, int lootSeconds, ArenaPick arenaPick) {}

    public record Keys(int firstJoinFree, double price) {
        public boolean buyable() {
            return price >= 0;
        }
    }

    public record Rewards(String label, List<String> winner, List<String> second, List<String> third) {
        public List<String> forPlace(int place) {
            return switch (place) {
                case 1 -> winner;
                case 2 -> second;
                case 3 -> third;
                default -> List.of();
            };
        }
    }

    public record Fighters(boolean armorToKiller, boolean allowElytra, Set<String> allowedCommands) {}

    public record Spectators(Set<String> allowedCommands) {}

    public record Storage(String type, String host, int port, String database,
                          String username, String password, int poolSize) {
        public boolean mysql() {
            return "mysql".equalsIgnoreCase(type);
        }
    }

    public static FestivalConfig load(FileConfiguration c) {
        var festival = new Festival(
                clamp(c.getInt("festival.max-players", 20), 2, 100),
                Math.max(2, c.getInt("festival.min-players", 2)),
                Math.max(5, c.getInt("festival.matchmaking-seconds", 300)),
                Math.max(1, c.getInt("festival.full-queue-seconds", 10)),
                Math.max(1, c.getInt("festival.countdown-seconds", 10)),
                Math.max(0, c.getInt("festival.loot-seconds", 60)),
                "random".equalsIgnoreCase(c.getString("festival.arena-pick")) ? ArenaPick.RANDOM : ArenaPick.ROTATION
        );

        var keys = new Keys(
                Math.max(0, c.getInt("keys.first-join-free", 1)),
                c.getDouble("keys.price", 250_000)
        );

        var rewards = new Rewards(
                c.getString("rewards.label", "10,000,000"),
                c.getStringList("rewards.winner"),
                c.getStringList("rewards.second"),
                c.getStringList("rewards.third")
        );

        var fighters = new Fighters(
                c.getBoolean("fighters.armor-to-killer", true),
                c.getBoolean("fighters.allow-elytra", false),
                commandSet(c.getStringList("fighters.allowed-commands"))
        );

        var spectators = new Spectators(commandSet(c.getStringList("spectators.allowed-commands")));

        ConfigurationSection sql = c.getConfigurationSection("storage.mysql");
        var storage = new Storage(
                c.getString("storage.type", "sqlite"),
                sql == null ? "localhost" : sql.getString("host", "localhost"),
                sql == null ? 3306 : sql.getInt("port", 3306),
                sql == null ? "radahn" : sql.getString("database", "radahn"),
                sql == null ? "root" : sql.getString("username", "root"),
                sql == null ? "" : sql.getString("password", ""),
                sql == null ? 6 : Math.max(2, sql.getInt("pool-size", 6))
        );

        return new FestivalConfig(festival, keys, rewards, fighters, spectators,
                Math.max(100, c.getInt("regeneration.blocks-per-tick", 4000)),
                clamp(c.getInt("regeneration.parallel-chunks", 6), 1, 64), storage,
                new Cinematics(clamp(c.getInt("cinematics.lift-ticks", 40), 10, 200),
                        clamp(c.getInt("cinematics.chains", 4), 2, 8)),
                new Setup(clamp(c.getInt("arena-setup.circle-below", 5), 0, 256),
                        clamp(c.getInt("arena-setup.circle-above", 30), 1, 384),
                        clamp(c.getInt("arena-setup.flash-seconds", 10), 0, 120),
                        c.getBoolean("arena-setup.status-after-setup", true)));
    }

    private static Set<String> commandSet(List<String> raw) {
        // "leave" is always allowed, otherwise people could get stuck in here
        var set = raw.stream()
                .map(s -> s.toLowerCase(Locale.ROOT).replace("/", "").trim())
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        set.add("leave");
        return Set.copyOf(set);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
