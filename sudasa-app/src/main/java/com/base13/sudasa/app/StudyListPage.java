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

/** All subjects with their topics, or all open questions. */
final class StudyListPage implements Page {

    static final String SUBJECTS = "studies.subjects";
    static final String QUESTIONS = "studies.questions";

    private final MainWindow window;
    private final String view;
    private final VBox content = new VBox(8);
    private final ScrollPane root = new ScrollPane(content);

    StudyListPage(MainWindow window, String view) {
        this.window = window;
        this.view = view;
        content.setPadding(new Insets(24, 32, 32, 32));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }
    String title() { return view.equals(SUBJECTS) ? "Domains" : "Open questions"; }

    @Override public void refresh() {
        Label title = new Label(title());
        title.getStyleClass().add("title-2");
        content.getChildren().setAll(title);
        Dialogs.attempt("The page could not be loaded", () -> {
            if (view.equals(SUBJECTS)) subjects();
            else questions();
        });
    }

    private void subjects() throws Exception {
        List<Node> nodes = window.context().workspace().all();
        Optional<Node> top = nodes.stream().filter(n -> SUBJECTS.equals(n.view())).findFirst();
        if (top.isEmpty()) return;
        Button add = new Button("New domain…");
        add.setOnAction(e -> window.addStudy(top.get(), StudyService.Level.DOMAIN));
        content.getChildren().addAll(note("Each domain can hold sub-domains, topics and sub-topics, and each of them can have its own folders. "
                + "Open one to read what is in its folders, ask questions and keep the answers. AI is used only when you choose it."), add);
        addTopics(nodes, top.get().id(), 0);
    }

    private void addTopics(List<Node> nodes, long parent, int depth) throws Exception {
        for (Node n : nodes) {
            if (n.isDocument() || n.parentId() == null || n.parentId() != parent) continue;
            Hyperlink link = new Hyperlink(n.title());
            link.setOnAction(e -> window.show(n));
            var studies = window.context().studies();
            int folders = studies.folders(n).size();
            Label about = new Label(studies.level(n) + (folders == 0 ? "" : folders == 1 ? "  ·  1 folder" : "  ·  " + folders + " folders"));
            about.getStyleClass().addAll("text-small", "text-muted");
            HBox line = new HBox(10, link, about);
            line.setAlignment(Pos.CENTER_LEFT);
            VBox.setMargin(line, new Insets(0, 0, 0, depth * 24));
            content.getChildren().add(line);
            addTopics(nodes, n.id(), depth + 1);
        }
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
