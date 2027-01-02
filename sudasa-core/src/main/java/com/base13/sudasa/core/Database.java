package com.base13.sudasa.core;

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
    static final List<List<String>> MIGRATIONS = List.of(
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
                    "CREATE TABLE knowledge_folder (path TEXT PRIMARY KEY, label TEXT NOT NULL)"),
            List.of("ALTER TABLE node ADD COLUMN view TEXT",
                    "UPDATE node SET view = 'plans.all' WHERE module = 'plans' AND kind = 'ACTIVITY'",
                    """
                    UPDATE node SET view = CASE title WHEN 'Annual' THEN 'plans.year' WHEN 'Monthly' THEN 'plans.month'
                        WHEN 'Weekly' THEN 'plans.week' WHEN 'Daily' THEN 'plans.day' END
                    WHERE module = 'plans' AND kind = 'FOLDER'
                        AND parent_id IN (SELECT id FROM node WHERE module = 'plans' AND kind = 'ACTIVITY')""",
                    """
                    CREATE TABLE plan_category (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        parent_id INTEGER REFERENCES plan_category(id),
                        name TEXT NOT NULL
                    )""",
                    "INSERT INTO plan_category(id, parent_id, name) VALUES (1, NULL, 'Personal'), (2, NULL, 'Work'), "
                            + "(3, 1, 'Health'), (4, 1, 'Family'), (5, 1, 'Finance'), (6, 1, 'Learning'), "
                            + "(7, 2, 'Projects'), (8, 2, 'Meetings')",
                    """
                    CREATE TABLE plan_item (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        parent_id INTEGER REFERENCES plan_item(id),
                        type TEXT NOT NULL,
                        period TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        category_id INTEGER REFERENCES plan_category(id),
                        start_date TEXT,
                        due_date TEXT,
                        priority TEXT NOT NULL,
                        status TEXT NOT NULL,
                        percent INTEGER NOT NULL DEFAULT 0 CHECK (percent BETWEEN 0 AND 100),
                        from_children INTEGER NOT NULL DEFAULT 1,
                        repeat TEXT NOT NULL DEFAULT 'NONE',
                        repeat_day INTEGER,
                        notes_node INTEGER REFERENCES node(id),
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        deleted_at INTEGER
                    )""",
                    "CREATE INDEX plan_item_parent ON plan_item(parent_id)",
                    """
                    CREATE TABLE plan_comment (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        item_id INTEGER NOT NULL REFERENCES plan_item(id),
                        text TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )""",
                    "CREATE INDEX plan_comment_item ON plan_comment(item_id)",
                    """
                    CREATE TABLE plan_event (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        item_id INTEGER NOT NULL REFERENCES plan_item(id),
                        what TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )""",
                    "CREATE INDEX plan_event_item ON plan_event(item_id)"),
            List.of("UPDATE node SET view = 'studies.topic' WHERE module = 'studies' AND kind = 'ACTIVITY'",
                    """
                    UPDATE node SET view = CASE title WHEN 'Subjects' THEN 'studies.subjects' WHEN 'Questions' THEN 'studies.questions' END
                    WHERE module = 'studies' AND kind = 'FOLDER'
                        AND parent_id IN (SELECT id FROM node WHERE module = 'studies' AND kind = 'ACTIVITY')""",
                    """
                    WITH RECURSIVE sub(id) AS (SELECT id FROM node WHERE view = 'studies.subjects'
                        UNION SELECT n.id FROM node n JOIN sub ON n.parent_id = sub.id)
                    UPDATE node SET view = 'studies.topic' WHERE kind = 'FOLDER' AND view IS NULL AND id IN (SELECT id FROM sub)""",
                    """
                    CREATE TABLE study_topic (
                        node_id INTEGER PRIMARY KEY REFERENCES node(id),
                        skill TEXT,
                        folder TEXT NOT NULL DEFAULT ''
                    )""",
                    """
                    CREATE TABLE study_entry (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        node_id INTEGER NOT NULL REFERENCES node(id),
                        mode TEXT NOT NULL,
                        question TEXT NOT NULL,
                        answer TEXT,
                        sources TEXT NOT NULL DEFAULT '',
                        answered_by TEXT,
                        created_at INTEGER NOT NULL
                    )""",
                    "CREATE INDEX study_entry_node ON study_entry(node_id)",
                    """
                    CREATE TABLE ai_usage (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        at INTEGER NOT NULL,
                        provider TEXT NOT NULL,
                        model TEXT NOT NULL,
                        input_tokens INTEGER NOT NULL,
                        output_tokens INTEGER NOT NULL,
                        cost REAL
                    )"""),
            List.of("UPDATE node SET view = 'news.all' WHERE module = 'news' AND kind = 'ACTIVITY'",
                    """
                    UPDATE node SET view = CASE title WHEN 'Daily Briefings' THEN 'news.briefs' WHEN 'Saved Articles' THEN 'news.saved' ELSE 'news.topic' END
                    WHERE module = 'news' AND kind = 'FOLDER' AND view IS NULL
                        AND parent_id IN (SELECT id FROM node WHERE module = 'news' AND kind = 'ACTIVITY')""",
                    "UPDATE node SET view = 'social.all' WHERE module = 'social' AND kind = 'ACTIVITY'",
                    """
                    UPDATE node SET view = CASE title WHEN 'Blogs' THEN 'social.BLOGS' WHEN 'LinkedIn' THEN 'social.LINKEDIN'
                        WHEN 'Instagram' THEN 'social.INSTAGRAM' WHEN 'YouTube' THEN 'social.YOUTUBE' END
                    WHERE module = 'social' AND kind = 'FOLDER'
                        AND parent_id IN (SELECT id FROM node WHERE module = 'social' AND kind = 'ACTIVITY')""",
                    "CREATE TABLE news_topic (node_id INTEGER PRIMARY KEY REFERENCES node(id), words TEXT NOT NULL)",
                    """
                    CREATE TABLE news_source (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        title TEXT NOT NULL,
                        url TEXT NOT NULL UNIQUE,
                        topic_id INTEGER REFERENCES node(id),
                        enabled INTEGER NOT NULL DEFAULT 1,
                        checked_at INTEGER,
                        problem TEXT,
                        etag TEXT,
                        modified TEXT
                    )""",
                    """
                    CREATE TABLE news_article (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        source_id INTEGER REFERENCES news_source(id) ON DELETE SET NULL,
                        publisher TEXT NOT NULL,
                        url TEXT NOT NULL UNIQUE,
                        title TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        author TEXT NOT NULL,
                        published_at INTEGER NOT NULL,
                        fetched_at INTEGER NOT NULL,
                        story_id INTEGER NOT NULL,
                        saved INTEGER NOT NULL DEFAULT 0,
                        note TEXT NOT NULL DEFAULT '',
                        tags TEXT NOT NULL DEFAULT '',
                        explanation TEXT NOT NULL DEFAULT ''
                    )""",
                    "CREATE INDEX news_article_time ON news_article(published_at)",
                    "CREATE INDEX news_article_story ON news_article(story_id)",
                    """
                    CREATE TABLE post (
                        node_id INTEGER PRIMARY KEY REFERENCES node(id),
                        platform TEXT NOT NULL,
                        type TEXT NOT NULL,
                        status TEXT NOT NULL,
                        material TEXT NOT NULL DEFAULT '',
                        sources TEXT NOT NULL DEFAULT '',
                        written_by TEXT,
                        saved_to TEXT,
                        published_on TEXT,
                        published_url TEXT NOT NULL DEFAULT ''
                    )""",
                    """
                    CREATE TABLE post_version (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        node_id INTEGER NOT NULL REFERENCES node(id),
                        at INTEGER NOT NULL,
                        text TEXT NOT NULL
                    )"""),
            List.of("UPDATE node SET title = 'Yearly' WHERE view = 'plans.year' AND title = 'Annual'",
                    """
                    UPDATE node SET position = position + 4 WHERE module = 'plans' AND parent_id IN (SELECT id FROM node WHERE view = 'plans.all')""",
                    """
                    UPDATE node SET position = CASE view WHEN 'plans.day' THEN 0 WHEN 'plans.week' THEN 1 WHEN 'plans.month' THEN 2 ELSE 3 END
                    WHERE view IN ('plans.day', 'plans.week', 'plans.month', 'plans.year')""",
                    "UPDATE node SET title = 'Domains' WHERE view = 'studies.subjects' AND title = 'Subjects'",
                    "ALTER TABLE study_topic ADD COLUMN level TEXT",
                    "CREATE TABLE study_folder (node_id INTEGER NOT NULL REFERENCES node(id), path TEXT NOT NULL, PRIMARY KEY (node_id, path))",
                    "INSERT INTO study_folder(node_id, path) SELECT node_id, folder FROM study_topic WHERE folder <> ''",
                    "ALTER TABLE news_topic ADD COLUMN place INTEGER NOT NULL DEFAULT 0",
                    """
                    UPDATE news_topic SET words = (SELECT title FROM node WHERE id = node_id)
                    WHERE words = '' AND node_id IN (SELECT id FROM node WHERE title <> 'World')""",
                    "UPDATE news_topic SET place = 1 WHERE node_id IN (SELECT id FROM node WHERE title IN ('India', 'World'))",
                    "ALTER TABLE news_article ADD COLUMN full_text TEXT NOT NULL DEFAULT ''",
                    // Why the whole text is missing or not complete; null until it has been asked for.
                    "ALTER TABLE news_article ADD COLUMN full_note TEXT"),
            List.of("ALTER TABLE plan_item ADD COLUMN code TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE plan_item ADD COLUMN project_type TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE plan_item ADD COLUMN goal_id INTEGER REFERENCES plan_item(id)",
                    """
                    CREATE TABLE project_contact (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        project_id INTEGER NOT NULL REFERENCES plan_item(id),
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        phone TEXT NOT NULL,
                        mail TEXT NOT NULL,
                        note TEXT NOT NULL
                    )""",
                    "ALTER TABLE plan_item ADD COLUMN contact_id INTEGER REFERENCES project_contact(id) ON DELETE SET NULL",
                    // Money is kept in hundredths.
                    "ALTER TABLE plan_item ADD COLUMN estimated INTEGER",
                    "ALTER TABLE plan_item ADD COLUMN actual INTEGER",
                    "CREATE TABLE project_option (kind TEXT NOT NULL, name TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (kind, name))",
                    "INSERT INTO project_option(kind, name) VALUES ('PROJECT', 'Personal'), ('PROJECT', 'Internal'), ('PROJECT', 'Client'), ('PROJECT', 'Research'), "
                            + "('CONTACT', 'Client'), ('CONTACT', 'Colleague'), ('CONTACT', 'Supplier'), ('CONTACT', 'Adviser'), ('CONTACT', 'Other')",
                    "UPDATE node SET title = 'Projects' WHERE view = 'plans.all' AND title = 'Plans'",
                    "UPDATE node SET title = 'Learning' WHERE view = 'studies.topic' AND kind = 'ACTIVITY' AND title IN ('Studies & Research', 'Studies')",
                    // Data that is already in use gets Reference just after Projects. New data gets it from ModuleRegistry.
                    """
                    UPDATE node SET position = position + 1 WHERE parent_id IS NULL
                        AND position > COALESCE((SELECT position FROM node WHERE view = 'plans.all' AND deleted_at IS NULL), 1)""",
                    """
                    INSERT INTO node(module, kind, title, view, position, created_at, updated_at)
                    SELECT 'reference', 'ACTIVITY', 'Reference', 'reference.all',
                        COALESCE((SELECT position FROM node WHERE view = 'plans.all' AND deleted_at IS NULL), 1) + 1, 0, 0
                    WHERE EXISTS (SELECT 1 FROM module_seen)""",
                    "INSERT INTO module_seen(id) SELECT 'reference' WHERE EXISTS (SELECT 1 FROM module_seen)",
                    "CREATE TABLE reference_category (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL COLLATE NOCASE UNIQUE, path TEXT NOT NULL)",
                    """
                    CREATE TABLE news_site (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        topic_id INTEGER NOT NULL REFERENCES node(id),
                        title TEXT NOT NULL,
                        url TEXT NOT NULL,
                        UNIQUE (topic_id, url)
                    )""",
                    // The websites of the suggested feeds that the user already added.
                    """
                    INSERT OR IGNORE INTO news_site(topic_id, title, url)
                    SELECT s.topic_id, s.title, w.column2 FROM news_source s JOIN (VALUES
                        ('https://www.thehindu.com/news/national/feeder/default.rss', 'https://www.thehindu.com/news/national/'),
                        ('https://feeds.bbci.co.uk/news/world/asia/india/rss.xml', 'https://www.bbc.com/news/world/asia/india'),
                        ('https://www.thehindu.com/news/international/feeder/default.rss', 'https://www.thehindu.com/news/international/'),
                        ('https://feeds.bbci.co.uk/news/world/rss.xml', 'https://www.bbc.com/news/world'),
                        ('https://www.thehindu.com/sci-tech/technology/feeder/default.rss', 'https://www.thehindu.com/sci-tech/technology/'),
                        ('https://feeds.bbci.co.uk/news/technology/rss.xml', 'https://www.bbc.com/news/technology'),
                        ('https://www.barandbench.com/feed', 'https://www.barandbench.com/'),
                        ('https://www.livelaw.in/google_feeds.xml', 'https://www.livelaw.in/'),
                        ('https://www.scobserver.in/feed', 'https://www.scobserver.in/')) w ON w.column1 = s.url
                    WHERE s.topic_id IS NOT NULL"""));

    public static final int SCHEMA_VERSION = MIGRATIONS.size();

    @FunctionalInterface public interface RowMapper<T> { T map(ResultSet row) throws SQLException; }
    @FunctionalInterface public interface Work<T> { T run() throws SQLException; }

    private final Connection connection;
    private final List<List<String>> migrations;

    /** Opens the user's data. */
    public Database(Path file) throws SQLException { this(file, MIGRATIONS); }

    /** Opens a database with its own schema. */
    Database(Path file, List<List<String>> migrations) throws SQLException {
        this.migrations = migrations;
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
        if (current > migrations.size()) {
            throw new SQLException("This data was last used by a newer version of SuDasa (schema " + current
                    + ", this version supports " + migrations.size() + "). Please install the newer version.");
        }
        for (int v = current; v < migrations.size(); v++) {
            int next = v + 1;
            List<String> statements = migrations.get(v);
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
