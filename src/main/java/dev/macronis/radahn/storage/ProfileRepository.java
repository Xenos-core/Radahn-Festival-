package dev.macronis.radahn.storage;

import dev.macronis.radahn.profile.FestivalProfile;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Plain JDBC, blocking. Only ever called from the io pool or the async pre-login event.
 */
public final class ProfileRepository {

    private static final String COLUMNS =
            "uuid, name, festival_keys, wins, kills, deaths, played, banned, ban_reason";

    private final Database db;

    public ProfileRepository(Database db) {
        this.db = db;
    }

    public Optional<FestivalProfile> find(UUID uuid) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("SELECT " + COLUMNS + " FROM radahn_players WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    public Optional<FestivalProfile> findByName(String name) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("SELECT " + COLUMNS + " FROM radahn_players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1")) {
            ps.setString(1, name.toLowerCase(Locale.ROOT));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    /** Creates the row for a brand new player and hands back their profile. */
    public FestivalProfile create(UUID uuid, String name, int startingKeys) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO radahn_players (uuid, name, name_lower, festival_keys, first_seen, last_seen) VALUES (?, ?, ?, ?, ?, ?)")) {
            long now = System.currentTimeMillis();
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setString(3, name.toLowerCase(Locale.ROOT));
            ps.setInt(4, startingKeys);
            ps.setLong(5, now);
            ps.setLong(6, now);
            ps.executeUpdate();
        }
        return new FestivalProfile(uuid, name, startingKeys, 0, 0, 0, 0, false, null);
    }

    public void save(FestivalProfile p) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("""
                     UPDATE radahn_players SET name = ?, name_lower = ?, festival_keys = ?, wins = ?,
                         kills = ?, deaths = ?, played = ?, banned = ?, ban_reason = ?, last_seen = ?
                     WHERE uuid = ?""")) {
            bindUpdate(ps, p);
            ps.executeUpdate();
        }
    }

    public void saveAll(List<FestivalProfile> profiles) throws SQLException {
        if (profiles.isEmpty()) return;
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("""
                     UPDATE radahn_players SET name = ?, name_lower = ?, festival_keys = ?, wins = ?,
                         kills = ?, deaths = ?, played = ?, banned = ?, ban_reason = ?, last_seen = ?
                     WHERE uuid = ?""")) {
            c.setAutoCommit(false);
            for (FestivalProfile p : profiles) {
                bindUpdate(ps, p);
                ps.addBatch();
            }
            ps.executeBatch();
            c.commit();
            c.setAutoCommit(true);
        }
    }

    /** For editing someone who isn't online. Never goes below zero. */
    public boolean addKeysOffline(UUID uuid, int delta) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE radahn_players SET festival_keys = " + db.greatest() + "(" + db.least()
                             + "(festival_keys + ?, 2147483647), 0) WHERE uuid = ?")) {
            ps.setInt(1, delta);
            ps.setString(2, uuid.toString());
            return ps.executeUpdate() > 0;
        }
    }

    public void seen(UUID uuid) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("UPDATE radahn_players SET last_seen = ? WHERE uuid = ?")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, uuid.toString());
            ps.executeUpdate();
        }
    }

    public boolean setKeysOffline(UUID uuid, int amount) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("UPDATE radahn_players SET festival_keys = ? WHERE uuid = ?")) {
            ps.setInt(1, Math.max(0, amount));
            ps.setString(2, uuid.toString());
            return ps.executeUpdate() > 0;
        }
    }

    public boolean setBanOffline(UUID uuid, boolean banned, String reason) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("UPDATE radahn_players SET banned = ?, ban_reason = ? WHERE uuid = ?")) {
            ps.setBoolean(1, banned);
            ps.setString(2, reason);
            ps.setString(3, uuid.toString());
            return ps.executeUpdate() > 0;
        }
    }

    public record TopEntry(UUID uuid, String name, int wins, int kills) {}

    public List<TopEntry> top(int limit) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT uuid, name, wins, kills FROM radahn_players ORDER BY wins DESC, kills DESC LIMIT ?")) {
            ps.setInt(1, limit);
            List<TopEntry> out = new ArrayList<>(limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TopEntry(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3), rs.getInt(4)));
                }
            }
            return out;
        }
    }

    private static void bindUpdate(PreparedStatement ps, FestivalProfile p) throws SQLException {
        ps.setString(1, p.name());
        ps.setString(2, p.name().toLowerCase(Locale.ROOT));
        ps.setInt(3, p.keys());
        ps.setInt(4, p.wins());
        ps.setInt(5, p.kills());
        ps.setInt(6, p.deaths());
        ps.setInt(7, p.played());
        ps.setBoolean(8, p.banned());
        ps.setString(9, p.banReason());
        ps.setLong(10, System.currentTimeMillis());
        ps.setString(11, p.uuid().toString());
    }

    private static FestivalProfile read(ResultSet rs) throws SQLException {
        return new FestivalProfile(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getInt("festival_keys"),
                rs.getInt("wins"),
                rs.getInt("kills"),
                rs.getInt("deaths"),
                rs.getInt("played"),
                rs.getBoolean("banned"),
                rs.getString("ban_reason"));
    }
}
