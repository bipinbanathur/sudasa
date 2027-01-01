package sudasa.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import javafx.geometry.Insets;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import sudasa.core.Node;

/** The first page: today's date and the documents worked on last. */
final class HomePage {

    private final MainWindow window;
    private final VBox content = new VBox(8);
    private final ScrollPane root = new ScrollPane(content);

    HomePage(MainWindow window) {
        this.window = window;
        content.setPadding(new Insets(28, 36, 28, 36));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }

    void refresh() {
        Label date = new Label(LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)));
        date.getStyleClass().add("title-2");
        Label heading = new Label("Recent documents");
        heading.getStyleClass().add("title-4");
        heading.setPadding(new Insets(16, 0, 0, 0));
        content.getChildren().setAll(date, heading);
        Dialogs.attempt("The recent documents could not be loaded", () -> {
            DateTimeFormatter time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());
            var recent = window.context().workspace().recentDocuments(12);
            for (Node node : recent) {
                Hyperlink link = new Hyperlink(node.title());
                link.setOnAction(e -> window.show(node));
                Label detail = new Label(window.context().workspace().location(node) + "  ·  " + time.format(node.updatedAt()));
                detail.getStyleClass().addAll("text-small", "text-muted");
                HBox row = new HBox(10, link, detail);
                row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                content.getChildren().add(row);
            }
            if (recent.isEmpty()) {
                Label hint = new Label("Nothing yet. Right-click an activity on the left and choose New document, "
                        + "or choose New activity above to add your own.");
                hint.setWrapText(true);
                content.getChildren().add(hint);
            }
        });
    }
}
