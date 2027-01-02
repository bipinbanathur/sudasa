package com.base13.sudasa.app;

import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.study.StudyService;

/** All open questions. */
final class StudyListPage implements Page {


    private final MainWindow window;
    private final VBox content = new VBox(8);
    private final ScrollPane root = new ScrollPane(content);

    StudyListPage(MainWindow window) {
        this.window = window;
        content.setPadding(new Insets(24, 32, 32, 32));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }
    String title() { return "Open questions"; }

    @Override public void refresh() {
        Label title = new Label(title());
        title.getStyleClass().add("title-2");
        content.getChildren().setAll(title);
        Dialogs.attempt("The page could not be loaded", () -> {
            questions();
        });
    }

    private void questions() throws Exception {
        List<StudyService.Entry> open = window.context().studies().openQuestions();
        content.getChildren().add(note(open.isEmpty() ? "No open questions. On a topic's page, write a question and choose Keep as open question."
                : "Questions you kept to answer later."));
        for (StudyService.Entry q : open) {
            Optional<Node> topic = window.context().workspace().find(q.topicId());
            if (topic.isEmpty()) continue;
            Hyperlink link = new Hyperlink(q.question().lines().findFirst().orElse(""));
            link.setWrapText(true);
            link.setOnAction(e -> {
                window.tree().refresh(topic.get().id());
                window.openStudy(topic.get()).show(q);
            });
            Label where = new Label(topic.get().title());
            where.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            where.getStyleClass().addAll("text-small", "text-muted");
            HBox row = new HBox(10, link, where);
            row.setAlignment(Pos.CENTER_LEFT);
            content.getChildren().add(row);
        }
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("text-muted");
        return label;
    }
}
