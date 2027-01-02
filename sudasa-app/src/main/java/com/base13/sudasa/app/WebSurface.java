package com.base13.sudasa.app;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.Node;

/** The part of {@link SafeBrowser} that draws a website. Used on the JavaFX thread only. */
abstract class WebSurface {

    final StringProperty address = new SimpleStringProperty("");
    final StringProperty title = new SimpleStringProperty("");
    final BooleanProperty loading = new SimpleBooleanProperty();
    final BooleanProperty failed = new SimpleBooleanProperty();
    final BooleanProperty canGoBack = new SimpleBooleanProperty();
    final BooleanProperty canGoForward = new SimpleBooleanProperty();

    abstract Node node();
    abstract void load(String address);
    abstract void back();
    abstract void forward();
    abstract void reload();
    /** Runs a script in the page. */
    abstract void run(String script);
    abstract void close();
}
