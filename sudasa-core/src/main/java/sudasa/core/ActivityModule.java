package sudasa.core;

import java.util.List;

/**
 * A built-in activity. Later steps add behaviour to a module; adding one here is enough
 * for it to appear in the tree the next time SuDasa starts.
 */
public interface ActivityModule {
    /** Stable key stored in the database. Never change it once released. */
    String id();
    String title();
    /** Sub-activities created the first time the module is seen. Use "A/B" for nesting. */
    List<String> initialFolders();
}
