package com.base13.sudasa.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.PauseTransition;
import javafx.concurrent.Worker;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.web.WebView;
import javafx.util.Duration;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.events.EventTarget;
import com.base13.sudasa.core.DocumentStore;
import com.base13.sudasa.core.library.HtmlPage;

/** Reads and changes one web page on the computer, as it looks or as its source. The page can't run scripts or reach the internet. */
final class HtmlEditor {

    private enum Mode { READ, WRITE, SOURCE }

    private static final Logger LOG = Logger.getLogger(HtmlEditor.class.getName());

    private final Path file;
    private final MarkdownEditor.Host host;
    private final WebView view = new WebView();
    private final TextArea source = new TextArea();
    private final BorderPane root = new BorderPane();
    private final HBox formatting = new HBox(2);
    private final ToggleGroup modes = new ToggleGroup();
    private final PauseTransition autosave = new PauseTransition(Duration.seconds(1));
    private final Path shell;
    private Mode mode = Mode.READ;
    /** What the file held when last read or written here. */
    private String onDisk;
    /** The page's source as far as it is known; changes made on the page itself are added by {@link #current}. */
    private String text;
    private boolean pageChanged;

    HtmlEditor(Path file, MarkdownEditor.Host host) throws IOException {
        this.file = file;
        this.host = host;
        onDisk = DocumentStore.readText(file);
        text = onDisk;
        shell = Files.createTempFile("sudasa-page-", ".html");
        shell.toFile().deleteOnExit();
        view.setContextMenuEnabled(false);
        view.getEngine().setCreatePopupHandler(null);
        view.getEngine().getLoadWorker().stateProperty().addListener((o, a, now) -> {
            if (now != Worker.State.SUCCEEDED || view.getEngine().getDocument() == null) return;
            EventTarget page = (EventTarget) view.getEngine().getDocument();
            page.addEventListener("click", this::clicked, true);
            page.addEventListener("input", e -> changed(), true);
            editable();
        });
        view.getEngine().locationProperty().addListener((o, a, now) -> {
            // Nothing on the page may lead somewhere else, such as a file dropped on it.
            if (now != null && !now.isEmpty() && !now.startsWith(shell.toUri().toString())) javafx.application.Platform.runLater(this::load);
        });
        source.getStyleClass().add("markdown-source");
        source.setWrapText(true);
        source.textProperty().addListener((o, a, b) -> {
            if (mode != Mode.SOURCE || b.equals(text)) return;
            text = b;
            host.status("Editing…");
            autosave.playFromStart();
        });
        source.focusedProperty().addListener((o, was, is) -> { if (!is) save(); });
        autosave.setOnFinished(e -> save());
        root.setTop(toolbar());
        root.setCenter(view);
        formatting.setDisable(true);
        load();
    }

    BorderPane root() { return root; }
    WebView view() { return view; }
    TextArea source() { return source; }

    private void load() {
        pageChanged = false;
        Dialogs.attempt("The page could not be shown", () -> {
            Files.writeString(shell, HtmlPage.closedOff(text, file.toAbsolutePath().getParent().toUri().toASCIIString()), StandardCharsets.UTF_8);
            view.getEngine().load(shell.toUri().toString());
        });
    }

    private void editable() {
        if (view.getEngine().getDocument() != null) view.getEngine().executeScript("if (document.body) document.body.contentEditable = " + (mode == Mode.WRITE ? "'true'" : "'inherit'"));
    }

    private void changed() {
        pageChanged = true;
        host.status("Editing…");
        autosave.playFromStart();
    }

    /** The source with what was changed on the page. */
    private String current() {
        if (pageChanged && view.getEngine().getDocument() != null) {
            text = HtmlPage.withBody(text, String.valueOf(view.getEngine().executeScript("document.body ? document.body.innerHTML : ''")));
            pageChanged = false;
        }
        return text;
    }

    /** Saves if needed. Returns false when the page could not be written. */
    boolean save() {
        autosave.stop();
        String value = current();
        if (DocumentStore.sameText(value, onDisk)) return true;
        try {
            host.beforeSave(file);
            Path kept = DocumentStore.saveChecked(file, onDisk, value);
            onDisk = value;
            host.saved();
            host.status(kept == null ? "Saved" : "Saved. Another program had changed this file; its version is kept as " + kept.getFileName());
            return true;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Save failed", e);
            host.status("NOT SAVED: " + e.getMessage());
            return false;
        }
    }

    /** Picks up an edit made in another program, unless there are unsaved changes here. */
    void reloadIfChangedOutside() {
        if (!DocumentStore.sameText(current(), onDisk) || !Files.exists(file)) return;
        try {
            String now = DocumentStore.readText(file);
            if (DocumentStore.sameText(now, onDisk)) return;
            onDisk = now;
            text = now;
            source.setText(now);
            load();
            host.status("Reloaded: another program changed this file");
        } catch (IOException e) {
            host.status("This file could not be read: " + e.getMessage());
        }
    }

    void show(boolean write, boolean asSource) {
        Mode next = asSource ? Mode.SOURCE : write ? Mode.WRITE : Mode.READ;
        if (next == mode) return;
        boolean was = mode == Mode.SOURCE;
        String now = current();
        mode = next;
        formatting.setDisable(mode != Mode.WRITE);
        modes.getToggles().get(next.ordinal()).setSelected(true);
        if (mode == Mode.SOURCE) {
            source.setText(now);
            root.setCenter(source);
            return;
        }
        root.setCenter(view);
        if (was) load();
        else editable();
        if (mode == Mode.WRITE) view.requestFocus();
    }

    private ToolBar toolbar() {
        HBox buttons = new HBox();
        for (Mode m : Mode.values()) {
            ToggleButton b = new ToggleButton(switch (m) { case READ -> "Read"; case WRITE -> "Write"; case SOURCE -> "Source"; });
            b.setToggleGroup(modes);
            b.setSelected(m == Mode.READ);
            b.getStyleClass().add(switch (m) { case READ -> "left-pill"; case WRITE -> "center-pill"; case SOURCE -> "right-pill"; });
            b.setOnAction(e -> {
                b.setSelected(true);
                show(m == Mode.WRITE, m == Mode.SOURCE);
            });
            buttons.getChildren().add(b);
        }
        formatting.getChildren().addAll(format("B", "Bold", "bold", null), format("I", "Italic", "italic", null), format("U", "Underline", "underline", null),
                format("H", "Heading", "formatBlock", "h2"), format("Text", "Ordinary paragraph", "formatBlock", "p"), format("List", "Bulleted list", "insertUnorderedList", null),
                format("1. 2.", "Numbered list", "insertOrderedList", null), format("Undo", "Undo the last change", "undo", null));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return new ToolBar(formatting, space, buttons);
    }

    private Button format(String label, String hint, String command, String value) {
        Button b = new Button(label);
        b.getStyleClass().addAll("flat", "small");
        b.setTooltip(new Tooltip(hint));
        b.setFocusTraversable(false);
        b.setOnAction(e -> {
            view.getEngine().executeScript("document.execCommand('" + command + "', false, " + (value == null ? "null" : "'" + value + "'") + ")");
            changed();
        });
        return b;
    }

    private void clicked(org.w3c.dom.events.Event event) {
        for (Node n = (Node) event.getTarget(); n != null; n = n.getParentNode()) {
            if (!(n instanceof Element e) || !"a".equalsIgnoreCase(e.getTagName())) continue;
            String link = e.getAttribute("href");
            // A link to a place on the same page works by itself only without the folder address in front, so it is followed here.
            event.preventDefault();
            if (link == null || link.isBlank() || mode == Mode.WRITE) return;
            if (link.startsWith("#")) view.getEngine().executeScript("(function(i){var e=document.getElementById(i)||document.getElementsByName(i)[0]; if(e) e.scrollIntoView();})('"
                    + link.substring(1).replaceAll("[^\\p{L}\\p{N}_.:-]", "") + "')");
            else host.openLink(link);
            return;
        }
    }
}
