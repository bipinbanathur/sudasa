package com.base13.sudasa.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.PauseTransition;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;
import com.base13.sudasa.core.DocumentStore;
import com.base13.sudasa.core.Settings.ViewMode;

/** Reads and writes one Markdown file, with autosave. */
final class MarkdownEditor {

    interface Host {
        void status(String message);
        void openLink(String link);
        /** Called after each successful save. */
        void saved();
        /** Called before the file is changed. */
        default void beforeSave(Path file) throws IOException { }
    }

    private static final Logger LOG = Logger.getLogger(MarkdownEditor.class.getName());

    private final Path file;
    private final Host host;
    private final TextArea text = new TextArea();
    private final Preview preview;
    private final SplitPane split = new SplitPane();
    private final BorderPane root = new BorderPane();
    private final ToggleGroup modes = new ToggleGroup();
    private final HBox formatting = new HBox(2);
    private final PauseTransition autosave = new PauseTransition(Duration.seconds(1));
    private final PauseTransition render = new PauseTransition(Duration.millis(200));
    /** What the file held when last read or written here. */
    private String onDisk;

    MarkdownEditor(Path file, ViewMode mode, Host host) throws IOException {
        this.file = file;
        this.host = host;
        this.preview = new Preview(file.getParent(), host::openLink);
        // TextArea only keeps \n, so compare and save in that form.
        onDisk = Files.exists(file) ? DocumentStore.readText(file) : "";
        text.setText(onDisk);
        text.setWrapText(true);
        text.getStyleClass().add("markdown-source");
        text.textProperty().addListener((o, a, b) -> {
            host.status("Editing…");
            autosave.playFromStart();
            render.playFromStart();
        });
        text.focusedProperty().addListener((o, was, is) -> { if (!is) save(); });
        autosave.setOnFinished(e -> save());
        render.setOnFinished(e -> preview.update(text.getText()));
        split.setOrientation(Orientation.HORIZONTAL);
        root.setTop(toolbar(mode));
        root.setCenter(split);
        show(mode);
        preview.update(text.getText());
    }

    BorderPane root() { return root; }
    TextArea source() { return text; }
    Preview preview() { return preview; }
    Path file() { return file; }

    void style(boolean dark, int fontSize) { preview.style(dark, fontSize); }

    private boolean changed() { return !DocumentStore.sameText(text.getText(), onDisk); }

    /** Saves if needed. Returns false when the text could not be written. */
    boolean save() {
        autosave.stop();
        if (!changed()) return true;
        try {
            String value = text.getText();
            host.beforeSave(file);
            Path kept = DocumentStore.saveChecked(file, onDisk, value);
            onDisk = value;
            host.saved();
            host.status(kept == null ? "Saved"
                    : "Saved. Another program had changed this file; its version is kept as " + kept.getFileName());
            return true;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Save failed", e);
            host.status("NOT SAVED: " + e.getMessage());
            return false;
        }
    }

    /** Picks up an edit made in another program, unless there are unsaved changes here. */
    void reloadIfChangedOutside() {
        if (changed() || !Files.exists(file)) return;
        try {
            String now = DocumentStore.readText(file);
            if (DocumentStore.sameText(now, onDisk)) return;
            onDisk = now;
            text.setText(now);
            autosave.stop();
            host.status("Reloaded: another program changed this file");
        } catch (IOException e) {
            host.status("This file could not be read: " + e.getMessage());
        }
    }

    private void show(ViewMode mode) {
        switch (mode) {
            case READ -> split.getItems().setAll(preview.view());
            case EDIT -> split.getItems().setAll(text);
            case SPLIT -> {
                split.getItems().setAll(text, preview.view());
                split.setDividerPositions(0.5);
            }
        }
        formatting.setDisable(mode == ViewMode.READ);
    }

    private ToolBar toolbar(ViewMode initial) {
        HBox modeButtons = new HBox();
        for (ViewMode mode : ViewMode.values()) {
            ToggleButton b = new ToggleButton(switch (mode) { case READ -> "Read"; case SPLIT -> "Split"; case EDIT -> "Write"; });
            b.setToggleGroup(modes);
            b.setSelected(mode == initial);
            b.getStyleClass().add(switch (mode) { case READ -> "left-pill"; case SPLIT -> "center-pill"; case EDIT -> "right-pill"; });
            b.setOnAction(e -> {
                b.setSelected(true);
                show(mode);
            });
            modeButtons.getChildren().add(b);
        }
        formatting.getChildren().addAll(
                format("B", "Bold", () -> wrap("**", "**", "bold")),
                format("I", "Italic", () -> wrap("*", "*", "italic")),
                format("H", "Heading", () -> prefix("## ")),
                format("List", "Bulleted list", () -> prefix("- ")),
                format("To-do", "Checklist", () -> prefix("- [ ] ")),
                format("Quote", "Quotation", () -> prefix("> ")),
                format("Code", "Code block", () -> wrap("```\n", "\n```", "code")),
                format("Link", "Link", () -> wrap("[", "](https://)", "text")),
                format("Table", "Table", () -> wrap("\n| Column 1 | Column 2 |\n|---|---|\n| ", " |  |\n", "value")));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return new ToolBar(formatting, space, modeButtons);
    }

    private static Button format(String label, String hint, Runnable action) {
        Button b = new Button(label);
        b.getStyleClass().addAll("flat", "small");
        b.setTooltip(new Tooltip(hint));
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private void wrap(String before, String after, String placeholder) {
        int start = text.getSelection().getStart();
        String selected = text.getSelectedText().isEmpty() ? placeholder : text.getSelectedText();
        text.replaceSelection(before + selected + after);
        text.requestFocus();
        text.selectRange(start + before.length(), start + before.length() + selected.length());
    }

    /** Puts a marker before every selected line. */
    private void prefix(String marker) {
        String all = text.getText();
        int start = all.lastIndexOf('\n', text.getSelection().getStart() - 1) + 1;
        int end = Math.max(start, text.getSelection().getEnd());
        String lines = marker + all.substring(start, end).replace("\n", "\n" + marker);
        text.replaceText(start, end, lines);
        text.requestFocus();
        text.positionCaret(start + lines.length());
    }
}
