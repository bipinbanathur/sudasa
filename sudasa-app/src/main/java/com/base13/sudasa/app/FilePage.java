package com.base13.sudasa.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings;
import com.base13.sudasa.core.library.FileKind;

/** One of the user's own files: a PDF to read, or a Markdown or HTML file to read and change where it is. */
final class FilePage implements Page {

    private final MainWindow window;
    private final Path file;
    private final BorderPane root = new BorderPane();
    private PdfView pdf;
    private MarkdownEditor markdown;
    private HtmlEditor html;
    private boolean copied;

    FilePage(MainWindow window, Path file) {
        this.window = window;
        this.file = file;
        Label name = new Label(file.getFileName().toString());
        name.getStyleClass().add("title-4");
        name.setTooltip(new Tooltip(file.toString()));
        name.setMinWidth(60);
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox top = new HBox(8, name, space);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(12, 16, 10, 16));
        Dialogs.attempt("The topic could not be found", () -> {
            Optional<Node> topic = window.context().studies().topicFor(file);
            if (topic.isPresent()) top.getChildren().add(button("Study this with AI…", () -> window.study(topic.get(), file)));
        });
        top.getChildren().add(button("Open in its own program", () -> {
            if (save()) window.openFile(file);
        }));
        root.setTop(top);
        MarkdownEditor.Host host = new MarkdownEditor.Host() {
            @Override public void status(String message) { window.status(message); }
            @Override public void openLink(String link) { follow(link); }
            @Override public void saved() { }
            @Override public void beforeSave(Path f) throws IOException { keepOriginal(); }
        };
        try {
            if (!Files.isRegularFile(file)) throw new java.nio.file.NoSuchFileException(file.toString());
            switch (FileKind.of(file)) {
                case PDF -> {
                    pdf = new PdfView(file);
                    root.setCenter(pdf.root());
                }
                case MARKDOWN -> {
                    markdown = new MarkdownEditor(file, Settings.ViewMode.READ, host);
                    root.setCenter(markdown.root());
                }
                case HTML -> {
                    html = new HtmlEditor(file, host);
                    root.setCenter(html.root());
                }
            }
        } catch (IOException e) {
            root.setCenter(new Label(Files.exists(file) ? "This file could not be read." : "This file is no longer there."));
        }
    }

    BorderPane root() { return root; }
    PdfView pdf() { return pdf; }
    MarkdownEditor markdown() { return markdown; }
    HtmlEditor html() { return html; }

    /** The file as it was before the first change here stays in the backups folder. */
    private void keepOriginal() throws IOException {
        if (copied || !Files.exists(file)) return;
        Path folder = Files.createDirectories(window.context().paths().backups().resolve("Files before editing"));
        Files.copy(file, folder.resolve(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss-SSS").format(LocalDateTime.now()) + " " + file.getFileName()));
        copied = true;
    }

    /** A link to another file beside this one opens here too. */
    private void follow(String link) {
        if (link.matches("(?i)[a-z][a-z0-9+.-]+:.*")) {
            window.openLink(link);
            return;
        }
        try {
            Path target = Path.of(file.toUri().resolve(link.replace(" ", "%20").replaceAll("[#?].*", "")));
            if (Files.isRegularFile(target) && FileKind.of(target) != null) window.openPath(target);
            else window.status("That link leads to nothing SuDasa can open");
        } catch (RuntimeException e) {
            window.status("That link is not complete");
        }
    }

    @Override public boolean save() { return markdown != null ? markdown.save() : html == null || html.save(); }

    @Override public void refresh() {
        if (markdown != null) markdown.reloadIfChangedOutside();
        if (html != null) html.reloadIfChangedOutside();
    }

    @Override public void style(boolean dark, int fontSize) { if (markdown != null) markdown.style(dark, fontSize); }

    @Override public void closed() { if (pdf != null) pdf.close(); }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }
}
