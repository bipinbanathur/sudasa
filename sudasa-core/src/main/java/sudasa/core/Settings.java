package sudasa.core;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

/** User preferences, knowledge-base folders and output folders. Validates before it stores anything. */
public final class Settings {

    public enum Theme { LIGHT, DARK }
    public enum ViewMode { READ, SPLIT, EDIT }
    public enum Platform {
        BLOGS("Blogs"), LINKEDIN("LinkedIn"), INSTAGRAM("Instagram"), YOUTUBE("YouTube");
        private final String label;
        Platform(String label) { this.label = label; }
        public String label() { return label; }
    }
    public record KnowledgeFolder(String path, String label) { }

    public static final int MIN_FONT = 11;
    public static final int MAX_FONT = 24;

    private final Database db;

    public Settings(Database db) { this.db = db; }

    public Theme theme() throws SQLException { return Theme.valueOf(get("theme", Theme.LIGHT.name())); }
    public void theme(Theme value) throws SQLException { put("theme", value.name()); }

    public ViewMode viewMode() throws SQLException { return ViewMode.valueOf(get("view_mode", ViewMode.SPLIT.name())); }
    public void viewMode(ViewMode value) throws SQLException { put("view_mode", value.name()); }

    public int fontSize() throws SQLException { return Integer.parseInt(get("font_size", "14")); }
    public void fontSize(int value) throws SQLException {
        if (value < MIN_FONT || value > MAX_FONT) {
            throw new IllegalArgumentException("Text size must be between " + MIN_FONT + " and " + MAX_FONT + ".");
        }
        put("font_size", Integer.toString(value));
    }

    public List<KnowledgeFolder> knowledgeFolders() throws SQLException {
        return db.query("SELECT path, label FROM knowledge_folder ORDER BY label COLLATE NOCASE, path",
                r -> new KnowledgeFolder(r.getString(1), r.getString(2)));
    }

    /** Only remembers the folder. SuDasa never moves, copies or changes what is in it. */
    public void addKnowledgeFolder(String path) throws SQLException {
        Path folder = directory(path);
        for (KnowledgeFolder k : knowledgeFolders()) {
            Path other = Path.of(k.path());
            if (folder.equals(other)) throw new IllegalArgumentException("That folder is already in the list.");
            if (folder.startsWith(other)) throw new IllegalArgumentException("That folder is already covered by " + other + ".");
            if (other.startsWith(folder)) throw new IllegalArgumentException("That folder contains " + other + ", which is already in the list. Remove it first.");
        }
        Path name = folder.getFileName();
        db.update("INSERT INTO knowledge_folder(path, label) VALUES (?, ?)", folder.toString(),
                name == null ? folder.toString() : name.toString());
    }

    public void removeKnowledgeFolder(String path) throws SQLException {
        db.update("DELETE FROM knowledge_folder WHERE path = ?", path);
    }

    /** Empty when the user has not chosen one. */
    public String outputFolder(Platform platform) throws SQLException { return get("output." + platform.name(), ""); }

    public void outputFolder(Platform platform, String path) throws SQLException {
        put("output." + platform.name(), path.isBlank() ? "" : directory(path).toString());
    }

    private static Path directory(String text) {
        Path path;
        try {
            path = Path.of(text.strip());
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("That is not a valid folder path: " + text);
        }
        if (!path.isAbsolute()) throw new IllegalArgumentException("Please give the full path of the folder: " + text);
        if (!Files.isDirectory(path)) throw new IllegalArgumentException("This folder does not exist: " + text);
        if (!Files.isReadable(path)) throw new IllegalArgumentException("SuDasa can't read this folder: " + text);
        return path.normalize();
    }

    private String get(String key, String fallback) throws SQLException {
        return db.query("SELECT value FROM setting WHERE key = ?", r -> r.getString(1), key).stream().findFirst().orElse(fallback);
    }

    private void put(String key, String value) throws SQLException {
        db.update("INSERT INTO setting(key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value);
    }
}
