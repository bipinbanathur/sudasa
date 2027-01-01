package com.base13.sudasa.core;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The activity tree and its documents. */
public final class Workspace {

    public record SearchHit(Node node, String location, String excerpt) { }

    private static final Logger LOG = Logger.getLogger(Workspace.class.getName());
    private static final String COLUMNS = "id, parent_id, module, kind, title, file, position, view, created_at, updated_at";
    /** All descendants of a node, itself included. */
    private static final String SUBTREE = "WITH RECURSIVE sub(id) AS (SELECT ? UNION SELECT n.id FROM node n JOIN sub ON n.parent_id = sub.id) ";

    private final Database db;
    private final DocumentStore documents;

    public Workspace(Database db, DocumentStore documents) {
        this.db = db;
        this.documents = documents;
    }

    public DocumentStore documents() { return documents; }

    /** Adds modules this data has not seen before. One the user deleted stays deleted. */
    public void registerModules(List<ActivityModule> modules) throws SQLException {
        for (ActivityModule module : modules) {
            db.transaction(() -> {
                if (db.update("INSERT OR IGNORE INTO module_seen(id) VALUES (?)", module.id()) == 0) return null;
                long top = insert(null, module.id(), Node.Kind.ACTIVITY, module.title(), null);
                setView(top, module.view());
                Map<String, Long> made = new HashMap<>();
                for (ActivityModule.Folder folder : module.initialFolders()) {
                    long parent = top;
                    StringBuilder key = new StringBuilder();
                    for (String part : folder.path().split("/")) {
                        key.append('/').append(part);
                        Long existing = made.get(key.toString());
                        if (existing == null) {
                            existing = insert(parent, module.id(), Node.Kind.FOLDER, part, null);
                            made.put(key.toString(), existing);
                        }
                        parent = existing;
                    }
                    setView(parent, folder.view());
                }
                return null;
            });
        }
    }

    /** Every visible node, ordered so that siblings appear in display order. */
    public List<Node> all() throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM node WHERE deleted_at IS NULL ORDER BY position, id", Workspace::map);
    }

    public Optional<Node> find(long id) throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM node WHERE id = ? AND deleted_at IS NULL", Workspace::map, id)
                .stream().findFirst();
    }

    public List<Node> recentDocuments(int limit) throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM node WHERE deleted_at IS NULL AND kind = 'DOCUMENT' "
                + "ORDER BY updated_at DESC, id DESC LIMIT ?", Workspace::map, limit);
    }

    public Node createActivity(String title) throws SQLException {
        return find(insert(null, ModuleRegistry.CUSTOM, Node.Kind.ACTIVITY, clean(title), null)).orElseThrow();
    }

    public Node createFolder(Node parent, String title) throws SQLException {
        requireContainer(parent);
        return db.transaction(() -> {
            long id = insert(parent.id(), parent.module(), Node.Kind.FOLDER, clean(title), null);
            setView(id, viewInside(parent));
            return find(id).orElseThrow();
        });
    }

    public Node createDocument(Node parent, String title) throws SQLException, IOException {
        requireContainer(parent);
        String name = clean(title);
        try {
            return db.transaction(() -> {
                long next = db.query("SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'node'), 0) + 1",
                        r -> r.getLong(1)).getFirst();
                String file = parent.module() + "/" + DocumentStore.slug(name) + "-" + next + ".md";
                Node node = find(insert(parent.id(), parent.module(), Node.Kind.DOCUMENT, name, file)).orElseThrow();
                try {
                    documents.write(file, "# " + name + "\n\n");
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                return node;
            });
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /** Changes the title only. The file keeps its name, so links from other programs still work. */
    public void rename(Node node, String title) throws SQLException {
        db.update("UPDATE node SET title = ?, updated_at = ? WHERE id = ?", clean(title), now(), node.id());
    }

    public void touch(Node node) throws SQLException {
        db.update("UPDATE node SET updated_at = ? WHERE id = ?", now(), node.id());
    }

    /** Moves a node among its siblings; offset is -1 for up and 1 for down. */
    public void reorder(Node node, int offset) throws SQLException {
        db.transaction(() -> {
            List<Long> siblings = new ArrayList<>(db.query(
                    "SELECT id FROM node WHERE parent_id IS ? AND deleted_at IS NULL ORDER BY position, id",
                    r -> r.getLong(1), node.parentId()));
            int from = siblings.indexOf(node.id());
            int to = from + offset;
            if (from < 0 || to < 0 || to >= siblings.size()) return null;
            siblings.add(to, siblings.remove(from));
            for (int i = 0; i < siblings.size(); i++) {
                db.update("UPDATE node SET position = ? WHERE id = ?", i, siblings.get(i));
            }
            return null;
        });
    }

    public void move(Node node, Node newParent) throws SQLException {
        requireContainer(newParent);
        if (node.kind() == Node.Kind.ACTIVITY) throw new IllegalArgumentException("A top-level activity can't be moved into another one.");
        db.transaction(() -> {
            boolean inside = !db.query(SUBTREE + "SELECT 1 FROM sub WHERE id = ?", r -> 1, node.id(), newParent.id()).isEmpty();
            if (inside) throw new IllegalArgumentException("An item can't be moved into itself.");
            db.update("UPDATE node SET parent_id = ?, position = ? WHERE id = ?",
                    newParent.id(), nextPosition(newParent.id()), node.id());
            if (node.kind() == Node.Kind.FOLDER && (node.view() == null || node.view().endsWith(".topic"))) setView(node.id(), viewInside(newParent));
            db.update(SUBTREE + "UPDATE node SET module = ? WHERE id IN (SELECT id FROM sub)", node.id(), newParent.module());
            return null;
        });
    }

    /** Hides the node and everything in it. Files stay on disk until the user removes them. */
    public void delete(Node node) throws SQLException {
        long stamp = now();
        db.transaction(() -> {
            // One stamp per deletion identifies what to bring back together.
            long unique = Math.max(stamp, db.query("SELECT COALESCE(MAX(deleted_at), 0) + 1 FROM node", r -> r.getLong(1)).getFirst());
            return db.update(SUBTREE + "UPDATE node SET deleted_at = ? WHERE deleted_at IS NULL AND id IN (SELECT id FROM sub)",
                    node.id(), unique);
        });
    }

    /** The items the user deleted, newest first, without listing what was inside them. */
    public List<Node> deleted() throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM node n WHERE deleted_at IS NOT NULL AND NOT EXISTS "
                + "(SELECT 1 FROM node p WHERE p.id = n.parent_id AND p.deleted_at = n.deleted_at) ORDER BY deleted_at DESC", Workspace::map);
    }

    public void restore(Node node) throws SQLException {
        db.transaction(() -> {
            if (node.parentId() != null && find(node.parentId()).isEmpty()) {
                throw new IllegalArgumentException("The folder that held this item is deleted too. Restore that folder first.");
            }
            long stamp = db.query("SELECT deleted_at FROM node WHERE id = ?", r -> r.getLong(1), node.id()).getFirst();
            return db.update(SUBTREE + "UPDATE node SET deleted_at = NULL WHERE deleted_at = ? AND id IN (SELECT id FROM sub)",
                    node.id(), stamp);
        });
    }

    /** Finds items whose title or text contains every word. Reads the files, so outside edits are always found. */
    public List<SearchHit> search(String text, int limit) throws SQLException {
        List<String> words = List.of(text.toLowerCase(Locale.ROOT).strip().split("\\s+"));
        if (words.getFirst().isEmpty()) return List.of();
        List<Node> nodes = all();
        Map<Long, Node> byId = new HashMap<>();
        nodes.forEach(n -> byId.put(n.id(), n));
        List<SearchHit> titleHits = new ArrayList<>();
        List<SearchHit> bodyHits = new ArrayList<>();
        for (Node node : nodes) {
            String title = node.title().toLowerCase(Locale.ROOT);
            if (words.stream().allMatch(title::contains)) {
                titleHits.add(new SearchHit(node, location(node, byId), ""));
            } else if (node.isDocument()) {
                String body;
                try {
                    body = documents.read(node.file());
                } catch (IOException e) {
                    LOG.log(Level.WARNING, "Could not search document " + node.id(), e);
                    continue;
                }
                String all = title + "\n" + body.toLowerCase(Locale.ROOT);
                if (words.stream().allMatch(all::contains)) {
                    bodyHits.add(new SearchHit(node, location(node, byId), excerpt(body, words)));
                }
            }
        }
        titleHits.addAll(bodyHits);
        return titleHits.stream().limit(limit).toList();
    }

    static String excerpt(String body, List<String> words) {
        return body.lines().filter(line -> {
            String lower = line.toLowerCase(Locale.ROOT);
            return words.stream().anyMatch(lower::contains);
        }).findFirst().map(String::strip).map(l -> l.length() > 140 ? l.substring(0, 140) + "…" : l).orElse("");
    }

    public String location(Node node) throws SQLException {
        Map<Long, Node> byId = new HashMap<>();
        all().forEach(n -> byId.put(n.id(), n));
        return location(node, byId);
    }

    private static String location(Node node, Map<Long, Node> byId) {
        StringBuilder path = new StringBuilder();
        for (Node p = node.parentId() == null ? null : byId.get(node.parentId()); p != null;
                p = p.parentId() == null ? null : byId.get(p.parentId())) {
            path.insert(0, path.isEmpty() ? p.title() : p.title() + " › ");
        }
        return path.toString();
    }

    private long insert(Long parent, String module, Node.Kind kind, String title, String file) throws SQLException {
        long now = now();
        return db.insert("INSERT INTO node(parent_id, module, kind, title, file, position, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                parent, module, kind.name(), title, file, nextPosition(parent), now, now);
    }

    /** Folders inside Subjects, at any depth, are study topics. Folders directly inside News are news topics. */
    private static String viewInside(Node parent) {
        boolean study = "studies.subjects".equals(parent.view()) || parent.kind() == Node.Kind.FOLDER && "studies.topic".equals(parent.view());
        return study ? "studies.topic" : "news.all".equals(parent.view()) ? "news.topic" : null;
    }

    private void setView(long id, String view) throws SQLException {
        db.update("UPDATE node SET view = ? WHERE id = ?", view, id);
    }

    private int nextPosition(Long parent) throws SQLException {
        return db.query("SELECT COALESCE(MAX(position), -1) + 1 FROM node WHERE parent_id IS ?", r -> r.getInt(1), parent).getFirst();
    }

    private static void requireContainer(Node parent) {
        if (parent.isDocument()) throw new IllegalArgumentException("Choose an activity or folder, not a document.");
    }

    static String clean(String title) {
        String t = title == null ? "" : title.replaceAll("\\s+", " ").strip();
        if (t.isEmpty()) throw new IllegalArgumentException("Please enter a name.");
        if (t.length() > 200) throw new IllegalArgumentException("Please use a name of at most 200 characters.");
        return t;
    }

    private static long now() { return System.currentTimeMillis(); }

    private static Node map(ResultSet r) throws SQLException {
        long parent = r.getLong("parent_id");
        Long parentId = r.wasNull() ? null : parent;
        return new Node(r.getLong("id"), parentId, r.getString("module"), Node.Kind.valueOf(r.getString("kind")),
                r.getString("title"), r.getString("file"), r.getInt("position"), r.getString("view"),
                Instant.ofEpochMilli(r.getLong("created_at")), Instant.ofEpochMilli(r.getLong("updated_at")));
    }
}
