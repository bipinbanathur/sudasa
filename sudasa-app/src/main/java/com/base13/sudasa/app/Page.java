package com.base13.sudasa.app;

/** A built-in page shown in a tab. */
interface Page {
    /** Stores what is still being typed. False means it could not be stored. */
    default boolean save() { return true; }

    /** Called each time the tab is shown. */
    void refresh();

    default void style(boolean dark, int fontSize) { }
}
