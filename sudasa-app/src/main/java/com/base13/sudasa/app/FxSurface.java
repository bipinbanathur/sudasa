package com.base13.sudasa.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javafx.concurrent.Worker;
import javafx.scene.Node;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;

/** Draws websites with the browser that comes with JavaFX. It can't join the letters of Indian scripts, so it is used only where Edge is missing. */
final class FxSurface extends WebSurface {

    private static final String HIDE = "data:text/css;charset=utf-8;base64," + Base64.getEncoder().encodeToString(
            "video,audio,iframe,frame,embed,object{display:none!important}".getBytes(StandardCharsets.UTF_8));

    private final WebView view = new WebView();
    private final String clean;

    FxSurface(File store, String clean) {
        this.clean = clean;
        WebEngine engine = view.getEngine();
        engine.setUserDataDirectory(store);
        engine.setUserStyleSheetLocation(HIDE);
        engine.setCreatePopupHandler(null);
        engine.setOnAlert(null);
        engine.setConfirmHandler(m -> false);
        engine.setPromptHandler(p -> null);
        engine.documentProperty().addListener((o, a, page) -> { if (page != null) engine.executeScript(clean); });
        engine.locationProperty().addListener((o, a, now) -> {
            address.set(now == null || now.equals("about:blank") ? "" : now);
            if (now != null && !now.isEmpty() && !now.matches("(?i)(https?:|about:).*")) javafx.application.Platform.runLater(() -> engine.load("about:blank"));
        });
        engine.titleProperty().addListener((o, a, now) -> title.set(now == null ? "" : now));
        loading.bind(engine.getLoadWorker().runningProperty());
        engine.getLoadWorker().stateProperty().addListener((o, a, now) -> {
            if (now == Worker.State.SUCCEEDED) engine.executeScript(clean);
            failed.set(now == Worker.State.FAILED);
        });
        engine.getHistory().currentIndexProperty().addListener((o, a, now) -> {
            canGoBack.set(now.intValue() > 0);
            canGoForward.set(now.intValue() < engine.getHistory().getEntries().size() - 1);
        });
    }

    @Override Node node() { return view; }
    @Override void load(String address) { view.getEngine().load(address); }
    @Override void back() { view.getEngine().getHistory().go(-1); }
    @Override void forward() { view.getEngine().getHistory().go(1); }
    @Override void reload() { view.getEngine().reload(); }
    @Override void run(String script) { view.getEngine().executeScript(script); }
    @Override void close() { view.getEngine().load("about:blank"); }
}
