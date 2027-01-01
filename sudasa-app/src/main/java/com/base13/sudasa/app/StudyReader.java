package com.base13.sudasa.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.DocumentStore;
import com.base13.sudasa.core.MarkdownRenderer;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.knowledge.KnowledgeBase;
import com.base13.sudasa.core.knowledge.KnowledgeBase.Passage;

/** The linked folders of a domain or topic, and the text of the document chosen in them. Uses no AI and only reads. */
final class StudyReader {

    interface Explain { void explain(String question, List<Passage> passages); }

    private static final int PART = 25;
    private static final int SENT = 12;

    private final MainWindow window;
    private final SplitPane root = new SplitPane();
    private final VBox inside = new VBox(2);
    private final Label where = new Label();
    private final TreeView<Path> tree = new TreeView<>();
    private final FlowPane actions = new FlowPane(8, 8);
    private final Preview preview;
    private final Explain explain;
    private List<Path> roots = List.of();
    private final ChangeListener<Boolean> read;
    private Path shown;
    private int from;
    private List<Passage> passages = List.of();

    StudyReader(MainWindow window, Explain explain) {
        this.window = window;
        this.explain = explain;
        preview = new Preview(window.context().paths().documents(), window::openLink);
        where.setWrapText(true);
        where.getStyleClass().addAll("text-small", "text-muted");
        tree.setShowRoot(false);
        tree.setCellFactory(v -> new TreeCell<>() {
            @Override protected void updateItem(Path p, boolean empty) {
                super.updateItem(p, empty);
                setText(empty || p == null ? null : String.valueOf(p.getFileName() == null ? p : p.getFileName()));
                setGraphic(empty || p == null ? null : Icons.of(getTreeItem() instanceof Folder ? Node.Kind.FOLDER : Node.Kind.DOCUMENT));
                setTooltip(empty || p == null ? null : new Tooltip(p.toString()));
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null && !(b instanceof Folder) && b.getValue() != null) show(b.getValue());
        });
        VBox left = new VBox(8, inside, where, tree);
        left.setPadding(new Insets(12, 12, 12, 16));
        VBox.setVgrow(tree, Priority.ALWAYS);
        actions.setPadding(new Insets(12, 20, 8, 20));
        actions.setAlignment(Pos.CENTER_LEFT);
        BorderPane right = new BorderPane(preview.view());
        right.setTop(actions);
        root.getItems().setAll(left, right);
        root.setDividerPositions(0.34);
        preview.update("*Choose a document on the left to read it here.*");
        // A document opened before its text was read shows up as soon as it is.
        read = (o, a, is) -> { if (!is && shown != null && passages.isEmpty()) load(); };
        window.knowledge().running().addListener(new WeakChangeListener<>(read));
    }

    SplitPane root() { return root; }
    TreeView<Path> tree() { return tree; }
    Preview preview() { return preview; }

    void refresh(Node topic) throws Exception {
        var studies = window.context().studies();
        inside.getChildren().clear();
        for (Node n : studies.inside(topic)) {
            Hyperlink link = new Hyperlink(studies.level(n) + ": " + n.title());
            link.setOnAction(e -> window.show(n));
            inside.getChildren().add(link);
        }
        List<Path> own = studies.folders(topic);
        List<Path> now = studies.scope(topic);
        boolean all = now.isEmpty();
        if (all) now = window.context().settings().knowledgeFolders().stream().map(f -> Path.of(f.path())).toList();
        where.setText(!own.isEmpty() ? "Its folders" : !all ? "Folders linked above or inside it. Choose Folders to link its own."
                : now.isEmpty() ? "No folders yet. Choose Folders, then Link a folder." : "All your study folders. Choose Folders to link the ones that belong here.");
        if (now.equals(roots) && tree.getRoot() != null) return;
        roots = now;
        TreeItem<Path> top = new TreeItem<>();
        for (Path p : now) top.getChildren().add(new Folder(p));
        tree.setRoot(top);
        if (top.getChildren().size() == 1) top.getChildren().getFirst().setExpanded(true);
    }

    /** A folder whose content is read when it is opened. */
    private final class Folder extends TreeItem<Path> {
        private boolean asked;

        Folder(Path path) {
            super(path);
            getChildren().add(new TreeItem<>());
            expandedProperty().addListener((o, was, is) -> { if (is && !asked) fill(); });
        }

        private void fill() {
            asked = true;
            record Entry(Path path, boolean folder) { }
            Task<List<Entry>> task = new Task<>() {
                @Override protected List<Entry> call() throws Exception {
                    return KnowledgeBase.list(getFolder()).stream().map(p -> new Entry(p, Files.isDirectory(p))).toList();
                }
            };
            task.setOnSucceeded(e -> getChildren().setAll(task.getValue().stream().map(p -> p.folder() ? new Folder(p.path()) : new TreeItem<>(p.path())).toList()));
            task.setOnFailed(e -> {
                asked = false;
                setExpanded(false);
                window.status("This folder could not be opened: " + getFolder());
            });
            window.start("study-folder", task);
        }

        private Path getFolder() { return getValue(); }
    }

    void show(Path file) {
        shown = file;
        from = 0;
        load();
    }

    private record Part(String text, List<Passage> passages, int total) { }

    private void load() {
        Path file = shown;
        int start = from;
        KnowledgeBase knowledge = window.context().knowledge();
        boolean reading = window.knowledge().running().get();
        Task<Part> task = new Task<>() {
            @Override protected Part call() throws Exception {
                String name = MarkdownRenderer.escape(file.getFileName().toString());
                if (!Files.exists(file)) return new Part("# " + name + "\n\n*This document is no longer there.*", List.of(), 0);
                if (!KnowledgeBase.readable(file)) return new Part("# " + name + "\n\n*SuDasa can't show this kind of file. Open it in its own program.*", List.of(), 0);
                List<Passage> part = knowledge.read(file, start, PART);
                if (file.toString().toLowerCase(Locale.ROOT).endsWith(".md") && Files.size(file) < 1_000_000) {
                    return new Part(DocumentStore.readText(file), part, 0);
                }
                if (part.isEmpty()) {
                    String problem = knowledge.problem(file);
                    return new Part("# " + name + "\n\n*" + (problem != null ? "Its text could not be read: " + MarkdownRenderer.escape(problem) + " You can still open it in its own program."
                            : reading ? "SuDasa is still reading your folders. The text appears here when it is done." : "No text yet. Choose Look for changes now in Settings, under Knowledge base.") + "*", List.of(), 0);
                }
                StringBuilder text = new StringBuilder("# ").append(name).append("\n\n");
                String place = "";
                String heading = "";
                for (Passage p : part) {
                    if (!p.place().equals(place)) text.append("*").append(MarkdownRenderer.escape(place = p.place())).append("*\n\n");
                    if (!p.heading().equals(heading) && !p.heading().isBlank()) text.append("### ").append(MarkdownRenderer.escape(p.heading())).append("\n\n");
                    heading = p.heading();
                    for (String line : StudyPage.flowing(p).split("\\R")) text.append(MarkdownRenderer.escape(line)).append("\n\n");
                }
                return new Part(text.toString(), part, knowledge.length(file));
            }
        };
        task.setOnSucceeded(e -> {
            if (file.equals(shown) && start == from) fill(task.getValue());
        });
        task.setOnFailed(e -> Dialogs.error("The document could not be shown", task.getException()));
        window.start("study-read", task);
    }

    private void fill(Part part) {
        passages = part.passages();
        preview.update(part.text());
        actions.getChildren().setAll(button("Open the document", () -> {
            if (Files.exists(shown)) window.openFile(shown);
            else window.status("That document is no longer there");
        }));
        if (part.total() > PART) {
            Button back = button("‹ Back", () -> move(-PART));
            back.setDisable(from == 0);
            Button next = button("Next ›", () -> move(PART));
            next.setDisable(from + PART >= part.total());
            actions.getChildren().addAll(back, next, new Label("Part " + (from / PART + 1) + " of " + ((part.total() + PART - 1) / PART)));
        }
        if (!passages.isEmpty()) {
            Button ask = button("Explain this part with AI…", () -> {
                List<Passage> sent = passages.subList(0, Math.min(SENT, passages.size()));
                String place = sent.getFirst().place();
                explain.explain("Explain this part of " + shown.getFileName() + (place.isEmpty() ? "" : ", from " + place) + ".", sent);
            });
            ask.disableProperty().bind(window.ai().running());
            actions.getChildren().add(ask);
        }
    }

    private void move(int by) {
        from = Math.max(0, from + by);
        load();
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }
}
