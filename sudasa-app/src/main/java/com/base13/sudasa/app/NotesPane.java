package com.base13.sudasa.app;

import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings;

/** The notes of a project or a domain: a list on the left, and the chosen one to read and write on the right. */
final class NotesPane {

    interface Source {
        List<Node> notes() throws Exception;
        /** Makes a note, or returns null when the user changed their mind. */
        Node add() throws Exception;
        /** Where a note belongs, when that is not obvious. */
        default String place(Node note) { return ""; }
        default boolean movable() { return false; }
    }

    private final MainWindow window;
    private final Source source;
    private final ListView<Node> list = new ListView<>();
    private final BorderPane page = new BorderPane();
    private final SplitPane root;
    private final Button add;
    private MarkdownEditor editor;
    private Node shown;
    private boolean filling;

    NotesPane(MainWindow window, String adding, Source source) {
        this.window = window;
        this.source = source;
        list.setPlaceholder(new Label("No notes yet"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Node n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? null : source.place(n).isEmpty() ? n.title() : n.title() + "  ·  " + source.place(n));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, now) -> { if (!filling && now != null) open(now); });
        add = button(adding, () -> Dialogs.attempt("The note was not added", () -> {
            Node made = source.add();
            if (made != null) show(made);
        }));
        Button rename = button("Rename…", () -> change("The note was not renamed", n -> Dialogs.ask("Rename " + n.title(), n.title()).map(t -> () -> window.context().workspace().rename(n, t))));
        Button delete = button("Delete…", () -> change("The note was not deleted", n -> Dialogs.confirm("Delete " + n.title() + "?", "You can bring it back from Settings, under Deleted items.", "Delete")
                ? Optional.of(() -> window.context().workspace().delete(n)) : Optional.empty()));
        for (Button b : List.of(rename, delete)) b.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        FlowPane actions = new FlowPane(8, 8, add, rename, delete);
        if (source.movable()) {
            Button move = button("Move…", () -> {
                if (!save()) return;
                window.tree().move(list.getSelectionModel().getSelectedItem());
                refresh();
            });
            move.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
            actions.getChildren().add(2, move);
        }
        actions.setPadding(new Insets(12, 16, 10, 16));
        BorderPane left = new BorderPane(list);
        left.setTop(actions);
        left.setMinWidth(150);
        root = new SplitPane(left, page);
        root.setDividerPositions(0.3);
        SplitPane.setResizableWithParent(left, false);
    }

    SplitPane root() { return root; }
    ListView<Node> list() { return list; }
    MarkdownEditor editor() { return editor; }

    private void change(String failure, Function<Node, Optional<Dialogs.Action>> ask) {
        Node note = list.getSelectionModel().getSelectedItem();
        if (!save()) return;
        ask.apply(note).ifPresent(action -> {
            if (Dialogs.attempt(failure, action)) {
                window.titlesChanged();
                window.closeMissing();
                window.tree().refresh();
                refresh();
            }
        });
    }

    void show(Node note) {
        refresh();
        list.getItems().stream().filter(n -> n.id() == note.id()).findFirst().ifPresent(list.getSelectionModel()::select);
    }

    private void open(Node note) {
        if (shown != null && shown.id() == note.id()) return;
        if (!save()) {
            filling = true;
            list.getSelectionModel().select(shown);
            filling = false;
            return;
        }
        Dialogs.attempt("The note could not be opened", () -> {
            var file = window.context().workspace().documents().resolve(note.file());
            if (!Files.exists(file)) throw new java.io.IOException("Its file is missing: " + file);
            editor = new MarkdownEditor(file, window.context().settings().viewMode(), new MarkdownEditor.Host() {
                @Override public void status(String message) { window.status(message); }
                @Override public void openLink(String link) { window.openLink(link); }
                @Override public void saved() { Dialogs.attempt("The change time was not recorded", () -> window.context().workspace().touch(note)); }
            });
            editor.style(window.context().settings().theme() == Settings.Theme.DARK, window.context().settings().fontSize());
            shown = note;
            page.setCenter(editor.root());
        });
    }

    boolean save() { return editor == null || editor.save(); }

    void style(boolean dark, int fontSize) { if (editor != null) editor.style(dark, fontSize); }

    void refresh() {
        Dialogs.attempt("The notes could not be loaded", () -> {
            List<Node> notes = source.notes();
            filling = true;
            list.getItems().setAll(notes);
            Node now = shown == null ? null : notes.stream().filter(n -> n.id() == shown.id()).findFirst().orElse(null);
            if (now != null) {
                list.getSelectionModel().select(now);
                editor.reloadIfChangedOutside();
            }
            filling = false;
            if (now == null) {
                shown = null;
                editor = null;
                page.setCenter(new Label(notes.isEmpty() ? "Nothing written yet. Use the button on the left to start." : ""));
                if (!notes.isEmpty()) list.getSelectionModel().select(0);
            }
        });
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }
}
