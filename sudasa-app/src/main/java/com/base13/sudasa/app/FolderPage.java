package com.base13.sudasa.app;

import java.util.List;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;

/** What is inside an activity that has no page of its own. */
final class FolderPage implements Page {

    private final MainWindow window;
    private final long id;
    private final VBox content = new VBox(10);
    private final ScrollPane root = new ScrollPane(content);

    FolderPage(MainWindow window, Node folder) {
        this.window = window;
        this.id = folder.id();
        content.setPadding(new Insets(24, 32, 32, 32));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }

    @Override public void refresh() {
        Dialogs.attempt("The page could not be loaded", () -> {
            List<Node> nodes = window.context().workspace().all();
            Node folder = nodes.stream().filter(n -> n.id() == id).findFirst().orElse(null);
            if (folder == null) return;
            Label title = new Label(folder.title());
            title.getStyleClass().add("title-2");
            Button document = new Button("New document…");
            document.setOnAction(e -> window.tree().newDocument(folder));
            Button inside = new Button("New sub-activity…");
            inside.setOnAction(e -> window.tree().newFolder(folder));
            content.getChildren().setAll(title, new FlowPane(8, 8, document, inside));
            List<Node> items = nodes.stream().filter(n -> n.parentId() != null && n.parentId() == id).toList();
            for (Node n : items) {
                Hyperlink link = new Hyperlink(n.title(), Icons.of(n.kind()));
                link.setOnAction(e -> window.show(n));
                content.getChildren().add(link);
            }
            if (items.isEmpty()) {
                Label none = new Label("Nothing here yet.");
                none.getStyleClass().add("text-muted");
                content.getChildren().add(none);
            }
        });
    }
}
