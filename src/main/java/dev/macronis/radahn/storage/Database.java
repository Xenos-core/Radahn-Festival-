package dev.macronis.radahn.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.macronis.radahn.config.FestivalConfig;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;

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
        createTables();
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
                    first_seen  BIGINT       NOT NULL
                )""";

        try (Connection c = connection(); var st = c.createStatement()) {
            st.executeUpdate(players);
            st.executeUpdate("CREATE INDEX " + (mysql ? "" : "IF NOT EXISTS ")
                    + "idx_radahn_name ON radahn_players (name_lower)");
        } catch (SQLException e) {
            // mysql has no IF NOT EXISTS for indexes, a duplicate here is fine
            if (!mysql || !e.getMessage().toLowerCase().contains("duplicate")) {
                throw new IllegalStateException("Couldn't set up the database", e);
            }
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

    @Override
    public void close() {
        pool.close();
    }
}
