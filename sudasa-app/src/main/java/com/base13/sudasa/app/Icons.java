package com.base13.sudasa.app;

import javafx.scene.Node;
import javafx.scene.shape.SVGPath;

final class Icons {
    private Icons() { }

    static Node of(com.base13.sudasa.core.Node.Kind kind) {
        SVGPath path = new SVGPath();
        path.setContent(switch (kind) {
            case ACTIVITY -> "M1 1h5v5h-5z M8 1h5v5h-5z M1 8h5v5h-5z M8 8h5v5h-5z";
            case FOLDER -> "M0 2h5l1.5 2h7.5v8h-14z";
            case DOCUMENT -> "M2 0h6v4h4v10h-10z M9 0l3 3h-3z";
        });
        path.getStyleClass().addAll("tree-icon", kind.name().toLowerCase(java.util.Locale.ROOT));
        return path;
    }
}
