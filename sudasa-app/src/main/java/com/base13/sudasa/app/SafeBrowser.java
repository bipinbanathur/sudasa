package com.base13.sudasa.app;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.function.Consumer;
import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;

/**
 * Shows one website. New windows, video, sound, and pages inside the page (where most advertising comes from) are blocked.
 * What a website stores on the computer is thrown away when SuDasa closes.
 */
final class SafeBrowser {

    private static final String HIDE = "data:text/css;charset=utf-8;base64," + Base64.getEncoder().encodeToString(
            "video,audio,iframe,frame,embed,object{display:none!important}".getBytes(StandardCharsets.UTF_8));
    private static final String BLOCK = """
            (function () {
              if (window.__sudasa) return;
              window.__sudasa = true;
              window.open = function () { return null; };
              var media = window.HTMLMediaElement && HTMLMediaElement.prototype;
              if (media) {
                media.play = function () { return Promise.reject(new Error('Sound and video are turned off')); };
                media.load = function () { };
              }
              try { window.AudioContext = window.webkitAudioContext = undefined; } catch (e) { }
              var blocked = 'video,audio,iframe,frame,embed,object';
              function drop(e) {
                try { if (e.pause) e.pause(); } catch (x) { }
                e.removeAttribute('src');
                e.remove();
              }
              function clean(n) {
                if (n.nodeType !== 1 && n.nodeType !== 9) return;
                if (n.nodeType === 1 && n.matches(blocked)) { drop(n); return; }
                n.querySelectorAll(blocked).forEach(drop);
              }
              new MutationObserver(function (all) { all.forEach(function (m) { m.addedNodes.forEach(clean); }); })
                .observe(document, { childList: true, subtree: true });
              clean(document);
              document.addEventListener('click', function (e) {
                var a = e.target.closest && e.target.closest('a[target]');
                if (a) a.removeAttribute('target');
              }, true);
            })()""";

    private static File store;

    private final WebView view = new WebView();
    private final BorderPane root = new BorderPane(view);
    private final Label address = new Label();
    private final Label problem = new Label();
    private final String start;
    private boolean loaded;

    SafeBrowser(String start, Consumer<String> outside) {
        this.start = start;
        WebEngine engine = view.getEngine();
        engine.setUserDataDirectory(store());
        engine.setUserStyleSheetLocation(HIDE);
        engine.setCreatePopupHandler(null);
        engine.setOnAlert(null);
        engine.setConfirmHandler(m -> false);
        engine.setPromptHandler(p -> null);
        engine.documentProperty().addListener((o, a, page) -> { if (page != null) block(); });
        engine.locationProperty().addListener((o, a, now) -> {
            address.setText(now == null || now.equals("about:blank") ? "" : now);
            if (now != null && !now.isEmpty() && !now.matches("(?i)(https?:|about:).*")) javafx.application.Platform.runLater(() -> engine.load("about:blank"));
        });
        problem.setWrapText(true);
        problem.setVisible(false);
        problem.managedProperty().bind(problem.visibleProperty());
        problem.setPadding(new Insets(0, 16, 8, 16));
        Button back = button("‹", "Back", () -> engine.getHistory().go(-1));
        Button forward = button("›", "Forward", () -> engine.getHistory().go(1));
        engine.getHistory().currentIndexProperty().addListener((o, a, now) -> {
            back.setDisable(now.intValue() <= 0);
            forward.setDisable(now.intValue() >= engine.getHistory().getEntries().size() - 1);
        });
        back.setDisable(true);
        forward.setDisable(true);
        ProgressBar progress = new ProgressBar();
        progress.setPrefWidth(70);
        progress.progressProperty().bind(engine.getLoadWorker().progressProperty());
        progress.visibleProperty().bind(engine.getLoadWorker().runningProperty());
        engine.getLoadWorker().stateProperty().addListener((o, a, now) -> {
            if (now == Worker.State.SUCCEEDED) block();
            problem.setVisible(now == Worker.State.FAILED);
            if (now == Worker.State.FAILED) problem.setText("This page could not be opened here. Check the internet connection, or open it in your own browser.");
        });
        address.setMinWidth(40);
        address.getStyleClass().addAll("text-small", "text-muted");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox bar = new HBox(6, back, forward, button("Reload", "Load this page again", engine::reload), button("First page", start, () -> engine.load(start)), address, space, progress,
                button("Open in my browser", "With video, sound and everything else", () -> outside.accept(address.getText().isEmpty() ? start : address.getText())));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 12, 8, 12));
        root.setTop(new javafx.scene.layout.VBox(bar, problem));
    }

    BorderPane root() { return root; }
    WebEngine engine() { return view.getEngine(); }

    /** Loads the website the first time it is shown. */
    void begin() {
        if (loaded) return;
        loaded = true;
        view.getEngine().load(start);
    }

    /** Stops everything the page was doing. */
    void close() { view.getEngine().load("about:blank"); }

    private void block() { view.getEngine().executeScript(BLOCK); }

    private static Button button(String text, String hint, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setTooltip(new Tooltip(hint));
        b.setOnAction(e -> action.run());
        return b;
    }

    private static synchronized File store() {
        if (store == null) {
            try {
                store = Files.createTempDirectory("sudasa-browser-").toFile();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            File mine = store;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> delete(mine)));
        }
        return store;
    }

    private static void delete(File f) {
        File[] inside = Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (inside != null) for (File i : inside) delete(i);
        f.delete();
    }
}
