package com.base13.sudasa.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The schema of the knowledge-base index. */
public final class IndexDatabase {

    private static final Logger LOG = Logger.getLogger(IndexDatabase.class.getName());

    // Porter matches word forms (amend, amendment). Marks (M*) belong to words in Hindi and other Indian scripts.
    private static final List<List<String>> MIGRATIONS = List.of(List.of(
            "CREATE TABLE doc (id INTEGER PRIMARY KEY, path TEXT NOT NULL UNIQUE, size INTEGER NOT NULL, modified INTEGER NOT NULL, problem TEXT)",
            "CREATE TABLE passage (id INTEGER PRIMARY KEY, doc_id INTEGER NOT NULL REFERENCES doc(id) ON DELETE CASCADE, place TEXT NOT NULL, "
                    + "heading TEXT NOT NULL, text TEXT NOT NULL, name TEXT NOT NULL)",
            "CREATE INDEX passage_doc ON passage(doc_id)",
            "CREATE VIRTUAL TABLE passage_text USING fts5(text, heading, name, content='passage', content_rowid='id', "
                    + "tokenize=\"porter unicode61 categories 'L* M* N* Co'\")",
            "CREATE TRIGGER passage_added AFTER INSERT ON passage BEGIN "
                    + "INSERT INTO passage_text(rowid, text, heading, name) VALUES (new.id, new.text, new.heading, new.name); END",
            "CREATE TRIGGER passage_removed AFTER DELETE ON passage BEGIN "
                    + "INSERT INTO passage_text(passage_text, rowid, text, heading, name) VALUES ('delete', old.id, old.text, old.heading, old.name); END"));

    private IndexDatabase() { }

    /** Opens the index. A damaged one is thrown away, because it can be built again from the folders. */
    public static Database open(Path file) throws SQLException {
        try {
            return new Database(file, MIGRATIONS);
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "The index could not be opened and is being rebuilt", e);
            try {
                Files.deleteIfExists(file);
                Files.deleteIfExists(file.resolveSibling(file.getFileName() + "-journal"));
            } catch (IOException io) {
                throw new UncheckedIOException(io);
            }
            return new Database(file, MIGRATIONS);
        }
    }
}
