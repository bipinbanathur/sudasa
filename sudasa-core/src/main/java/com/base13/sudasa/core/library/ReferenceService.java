package com.base13.sudasa.core.library;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import com.base13.sudasa.core.Database;
import com.base13.sudasa.core.Settings;

/** The categories of Reference, each with a folder on the computer. */
public final class ReferenceService {

    /** The id is 0 until it is stored. */
    public record Category(long id, String name, Path folder) { }

    private final Database db;

    public ReferenceService(Database db) { this.db = db; }

    public List<Category> categories() throws SQLException {
        return db.query("SELECT id, name, path FROM reference_category ORDER BY name", r -> new Category(r.getLong(1), r.getString(2), Path.of(r.getString(3))));
    }

    /** Adds the category when its id is 0, otherwise stores the changes. Without a name it takes that of the folder. */
    public Category save(Category c) throws SQLException {
        Path folder = Settings.directory(c.folder().toString());
        String name = c.name().replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) name = folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
        for (Category other : categories()) {
            if (other.id() != c.id() && other.name().equalsIgnoreCase(name)) throw new IllegalArgumentException("There is already a category called " + other.name() + ".");
        }
        long id = c.id();
        if (id == 0) id = db.insert("INSERT INTO reference_category(name, path) VALUES (?, ?)", name, folder.toString());
        else db.update("UPDATE reference_category SET name = ?, path = ? WHERE id = ?", name, folder.toString(), id);
        return new Category(id, name, folder);
    }

    /** Only forgets the category. The folder and its files stay as they are. */
    public void remove(Category c) throws SQLException { db.update("DELETE FROM reference_category WHERE id = ?", c.id()); }
}
