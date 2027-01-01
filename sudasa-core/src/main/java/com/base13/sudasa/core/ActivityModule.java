package com.base13.sudasa.core;

import java.util.List;

/**
 * A built-in activity. Later steps add behaviour to a module; adding one here is enough
 * for it to appear in the tree the next time SuDasa starts.
 */
public interface ActivityModule {
    /** Stable key stored in the database. Never change it once released. */
    String id();
    String title();
    /** Page opened by the activity itself, or null. */
    String view();
    /** Sub-activities created the first time the module is seen. */
    List<Folder> initialFolders();

    /** Use "A/B" in the path for nesting. The view is the page the folder opens, or null. */
    record Folder(String path, String view) { }
}
