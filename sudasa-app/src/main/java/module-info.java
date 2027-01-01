module sudasa.app {
    requires sudasa.core;
    requires java.logging;
    requires java.desktop;
    requires jdk.jsobject;
    requires javafx.controls;
    requires javafx.web;
    requires atlantafx.base;
    exports sudasa.app to javafx.graphics;
}
