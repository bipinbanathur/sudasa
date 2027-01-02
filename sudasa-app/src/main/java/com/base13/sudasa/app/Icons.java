package com.base13.sudasa.app;

import javafx.scene.Node;
import javafx.scene.shape.SVGPath;

final class Icons {
    private Icons() { }

    /** The icon of a tree entry. Websites and projects look different from documents. */
    static Node of(com.base13.sudasa.core.Node node) {
        String shape = node.view() == null ? null : node.view().startsWith("site:") ? "M7 0a7 7 0 1 0 0 14a7 7 0 1 0 0-14z M1 6.4h12v1.2h-12z M6.4 1h1.2v12h-1.2z"
                : node.view().startsWith("project:") ? "M2 0h1.5v14h-1.5z M4 1h9l-2.5 3.5l2.5 3.5h-9z" : node.view().equals("projects.dashboard") ? "M1 8h3v5h-3z M5.5 4h3v9h-3z M10 1h3v12h-3z"
                : node.view().equals(PlansPage.TASKS) ? "M1 2h2.5v2.5h-2.5z M5 2.5h8v1.5h-8z M1 6h2.5v2.5h-2.5z M5 6.5h8v1.5h-8z M1 10h2.5v2.5h-2.5z M5 10.5h8v1.5h-8z" : null;
        if (shape == null) return of(node.kind());
        SVGPath path = new SVGPath();
        path.setFillRule(javafx.scene.shape.FillRule.EVEN_ODD);
        path.setContent(shape);
        path.getStyleClass().addAll("tree-icon", "activity");
        return path;
    }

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
