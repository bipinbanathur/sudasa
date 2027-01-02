package com.base13.sudasa.app;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Shows one website. New windows, video, sound, adverts, and pages inside the page are blocked, and what covers the page is removed.
 * What a website stores on the computer is thrown away when SuDasa closes.
 */
final class SafeBrowser {

    /** Runs in every page. */
    private static final String CLEAN = script();
    private static File store;

    private final BorderPane root = new BorderPane();
    private final Label address = new Label();
    private final Label problem = new Label();
    private final ToggleButton hiding = new ToggleButton("Adverts hidden");
    private final Button back = button("‹", "Back", () -> surface().back());
    private final Button forward = button("›", "Forward", () -> surface().forward());
    private final ProgressBar progress = new ProgressBar();
    private final String start;
    private WebSurface surface;
    private boolean closed;

    SafeBrowser(String start, Consumer<String> outside) {
        this.start = start;
        problem.setWrapText(true);
        problem.managedProperty().bind(problem.visibleProperty());
        problem.setVisible(false);
        problem.setPadding(new Insets(0, 16, 8, 16));
        problem.setText("This page could not be opened here. Check the internet connection, or open it in your own browser.");
        progress.setPrefWidth(70);
        address.setMinWidth(40);
        address.getStyleClass().addAll("text-small", "text-muted");
        hiding.setSelected(true);
        hiding.setMinWidth(Region.USE_PREF_SIZE);
        hiding.setTooltip(new Tooltip("If something is missing on this page, click to show what was hidden"));
        hiding.setOnAction(e -> apply());
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox bar = new HBox(6, back, forward, button("Reload", "Load this page again", () -> surface().reload()), button("First page", start, () -> surface().load(start)), address, space, progress, hiding,
                button("Open in my browser", "With video, sound and everything else", () -> outside.accept(address.getText().isEmpty() ? start : address.getText())));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 12, 8, 12));
        root.setTop(new VBox(bar, problem));
        for (Button b : new Button[] {back, forward}) b.setDisable(true);
        progress.setVisible(false);
    }

    BorderPane root() { return root; }

    WebSurface surface() {
        begin();
        return surface;
    }

    private void apply() {
        hiding.setText(hiding.isSelected() ? "Adverts hidden" : "Adverts not hidden");
        surface().run("window.__sudasaClean && __sudasaClean(" + hiding.isSelected() + ")");
    }

    /** Loads the website the first time it is shown. */
    void begin() {
        if (surface != null || closed) return;
        use(EdgeSurface.possible() ? new EdgeSurface(store(), CLEAN, () -> { if (!closed) use(new FxSurface(store(), CLEAN)); }) : new FxSurface(store(), CLEAN));
    }

    private void use(WebSurface next) {
        surface = next;
        root.setCenter(next.node());
        address.textProperty().bind(next.address);
        back.disableProperty().unbind();
        back.disableProperty().bind(next.canGoBack.not());
        forward.disableProperty().unbind();
        forward.disableProperty().bind(next.canGoForward.not());
        progress.visibleProperty().bind(next.loading);
        problem.visibleProperty().bind(next.failed);
        next.loading.addListener((o, was, is) -> { if (!is && !hiding.isSelected()) apply(); });
        next.load(start);
    }

    /** Stops everything the page was doing. */
    void close() {
        closed = true;
        if (surface != null) surface.close();
    }

    private static Button button(String text, String hint, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setTooltip(new Tooltip(hint));
        b.setOnAction(e -> action.run());
        return b;
    }

    private static String script() {
        try (var in = SafeBrowser.class.getResourceAsStream("clean.js")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static synchronized File store() {
        if (store != null) return store;
        // The browser may still hold its files when SuDasa closes, so what was left last time goes now.
        File[] old = new File(System.getProperty("java.io.tmpdir")).listFiles((d, n) -> n.startsWith("sudasa-browser-"));
        if (old != null) Thread.ofVirtual().start(() -> { for (File f : old) if (!new File(f, "in-use").exists() || System.currentTimeMillis() - f.lastModified() > 7 * 24 * 3600_000L) delete(f); });
        try {
            store = Files.createTempDirectory("sudasa-browser-").toFile();
            File mark = new File(store, "in-use");
            Files.createFile(mark.toPath());
            File mine = store;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                mark.delete();
                delete(mine);
            }));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return store;
    }

    private static void delete(File f) {
        File[] inside = Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (inside != null) for (File i : inside) delete(i);
        f.delete();
    }
}
