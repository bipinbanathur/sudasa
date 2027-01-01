package sudasa.core;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** The single SQLite connection. Calls are synchronised because background tasks share it with the UI. */
public final class Database implements AutoCloseable {

    /** Each entry upgrades the schema by one version. Append only; never edit a released entry. */
    private static final List<List<String>> MIGRATIONS = List.of(
            List.of("""
                    CREATE TABLE node (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        parent_id INTEGER REFERENCES node(id),
                        module TEXT NOT NULL,
                        kind TEXT NOT NULL CHECK (kind IN ('ACTIVITY','FOLDER','DOCUMENT')),
                        title TEXT NOT NULL,
                        file TEXT UNIQUE,
                        position INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        deleted_at INTEGER,
                        CHECK ((kind = 'DOCUMENT') = (file IS NOT NULL))
                    )""",
                    "CREATE INDEX node_parent ON node(parent_id, position)",
                    "CREATE TABLE module_seen (id TEXT PRIMARY KEY)",
                    "CREATE TABLE setting (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
                    "CREATE TABLE knowledge_folder (path TEXT PRIMARY KEY, label TEXT NOT NULL)"));

    public static final int SCHEMA_VERSION = MIGRATIONS.size();

    @FunctionalInterface public interface RowMapper<T> { T map(ResultSet row) throws SQLException; }
    @FunctionalInterface public interface Work<T> { T run() throws SQLException; }

    private final Connection connection;

    public Database(Path file) throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite:" + file);
        try {
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA foreign_keys = ON");
                s.execute("PRAGMA busy_timeout = 5000");
            }
            migrate();
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    private void migrate() throws SQLException {
        int current = version();
        if (current > SCHEMA_VERSION) {
            throw new SQLException("This data was last used by a newer version of SuDasa (schema " + current
                    + ", this version supports " + SCHEMA_VERSION + "). Please install the newer version.");
        }
        for (int v = current; v < SCHEMA_VERSION; v++) {
            int next = v + 1;
            List<String> statements = MIGRATIONS.get(v);
            transaction(() -> {
                try (Statement s = connection.createStatement()) {
                    for (String sql : statements) s.execute(sql);
                    s.execute("PRAGMA user_version = " + next);
                }
                return null;
            });
        }
    }

    public synchronized int version() throws SQLException {
        return query("PRAGMA user_version", r -> r.getInt(1)).getFirst();
    }

    public synchronized <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) throws SQLException {
        try (PreparedStatement p = prepare(sql, args); ResultSet rows = p.executeQuery()) {
            List<T> result = new ArrayList<>();
            while (rows.next()) result.add(mapper.map(rows));
            return result;
        }
    }

    public synchronized int update(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = prepare(sql, args)) {
            return p.executeUpdate();
        }
    }

    public synchronized long insert(String sql, Object... args) throws SQLException {
        update(sql, args);
        return query("SELECT last_insert_rowid()", r -> r.getLong(1)).getFirst();
    }

    public synchronized <T> T transaction(Work<T> work) throws SQLException {
        if (!connection.getAutoCommit()) return work.run();
        connection.setAutoCommit(false);
        try {
            T result = work.run();
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    /** Writes a consistent copy, safe while the application is running. */
    public synchronized void copyTo(Path target) throws SQLException {
        update("VACUUM INTO ?", target.toString());
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        PreparedStatement p = connection.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    @Override public synchronized void close() throws SQLException { connection.close(); }
}
