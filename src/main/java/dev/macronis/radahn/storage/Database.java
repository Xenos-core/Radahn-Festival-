package dev.macronis.radahn.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.macronis.radahn.config.FestivalConfig;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

/**
 * Connection pool + schema. SQLite by default, MySQL/MariaDB if configured.
 * Every call on this goes through Tasks#io, never a region thread.
 */
public final class Database implements AutoCloseable {

    private final HikariDataSource pool;
    private final boolean mysql;

    public Database(File dataFolder, FestivalConfig.Storage cfg) {
        this.mysql = cfg.mysql();

        var hc = new HikariConfig();
        hc.setPoolName("radahn-db");

        if (mysql) {
            hc.setJdbcUrl("jdbc:mariadb://" + cfg.host() + ":" + cfg.port() + "/" + cfg.database());
            hc.setUsername(cfg.username());
            hc.setPassword(cfg.password());
            hc.setMaximumPoolSize(cfg.poolSize());
            hc.addDataSourceProperty("cachePrepStmts", "true");
            hc.addDataSourceProperty("useServerPrepStmts", "true");
        } else {
            File file = new File(dataFolder, "festival.db");
            hc.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
            // sqlite only really likes one writer at a time
            hc.setMaximumPoolSize(1);
            hc.addDataSourceProperty("journal_mode", "WAL");
            hc.addDataSourceProperty("synchronous", "NORMAL");
        }

        this.pool = new HikariDataSource(hc);
        try {
            createTables();
        } catch (RuntimeException e) {
            pool.close();
            throw e;
        }
    }

    private void createTables() {
        String players = """
                CREATE TABLE IF NOT EXISTS radahn_players (
                    uuid        CHAR(36)     NOT NULL PRIMARY KEY,
                    name        VARCHAR(16)  NOT NULL,
                    name_lower  VARCHAR(16)  NOT NULL,
                    festival_keys INT        NOT NULL DEFAULT 0,
                    wins        INT          NOT NULL DEFAULT 0,
                    kills       INT          NOT NULL DEFAULT 0,
                    deaths      INT          NOT NULL DEFAULT 0,
                    played      INT          NOT NULL DEFAULT 0,
                    banned      BOOLEAN      NOT NULL DEFAULT FALSE,
                    ban_reason  VARCHAR(255),
                    first_seen  BIGINT       NOT NULL,
                    last_seen   BIGINT       NOT NULL DEFAULT 0
                )""";

        try (Connection c = connection(); var st = c.createStatement()) {
            st.executeUpdate(players);
            // mysql has no IF NOT EXISTS for indexes, a duplicate here is fine
            tolerate(st, "CREATE INDEX " + (mysql ? "" : "IF NOT EXISTS ")
                    + "idx_radahn_name ON radahn_players (name_lower)", "duplicate");
            // older databases were made before last_seen existed
            tolerate(st, "ALTER TABLE radahn_players ADD COLUMN last_seen BIGINT NOT NULL DEFAULT 0", "duplicate column");
        } catch (SQLException e) {
            throw new IllegalStateException("Couldn't set up the database", e);
        }
    }

    private static void tolerate(Statement st, String sql, String expected) throws SQLException {
        try {
            st.executeUpdate(sql);
        } catch (SQLException e) {
            String msg = e.getMessage();
            if (msg == null || !msg.toLowerCase(Locale.ROOT).contains(expected)) throw e;
        }
    }

    public Connection connection() throws SQLException {
        return pool.getConnection();
    }

    public boolean mysql() {
        return mysql;
    }

    /** {@code GREATEST} on mysql, {@code MAX} on sqlite. */
    public String greatest() {
        return mysql ? "GREATEST" : "MAX";
    }

    /** {@code LEAST} on mysql, {@code MIN} on sqlite. */
    public String least() {
        return mysql ? "LEAST" : "MIN";
    }

    @Override
    public void close() {
        pool.close();
    }
}
