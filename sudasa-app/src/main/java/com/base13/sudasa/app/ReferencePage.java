package com.base13.sudasa.app;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** The categories of Reference with their folders. The files themselves are in the tree. */
final class ReferencePage implements Page {

    private final MainWindow window;
    private final VBox content = new VBox(10);
    private final ScrollPane root = new ScrollPane(content);

    ReferencePage(MainWindow window) {
        this.window = window;
        content.setPadding(new Insets(24, 32, 32, 32));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }

    @Override public void refresh() {
        Dialogs.attempt("The categories could not be loaded", () -> {
            Label title = new Label("Reference");
            title.getStyleClass().add("title-2");
            Label note = new Label("Each category stands for a folder on your computer. Open it in the tree on the left to see its PDF, Markdown and HTML files, and click one to read it here. "
                    + "Markdown and HTML files can also be changed here.");
            note.setWrapText(true);
            note.getStyleClass().add("text-muted");
            Button change = new Button("Choose categories and folders…");
            change.setOnAction(e -> window.openSettings().select("Reference"));
            content.getChildren().setAll(title, note, change);
            for (var c : window.context().reference().categories()) {
                Hyperlink link = new Hyperlink(c.name());
                link.setOnAction(e -> window.tree().expand("reference:" + c.id()));
                Label where = new Label(c.folder().toString());
                where.getStyleClass().addAll("text-small", "text-muted");
                HBox line = new HBox(10, link, where);
                line.setAlignment(Pos.CENTER_LEFT);
                content.getChildren().add(line);
            }
        });
    }
}
