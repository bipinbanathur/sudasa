package com.base13.sudasa.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import javafx.concurrent.Worker;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.events.EventTarget;
import com.base13.sudasa.core.MarkdownRenderer;

/** Shows rendered Markdown. The page can't run scripts or fetch anything from the internet. */
final class Preview {

    private static final MarkdownRenderer RENDERER = new MarkdownRenderer();

    private final WebView view = new WebView();
    private final Path folder;
    private final Consumer<String> openLink;
    private String html = "";

    Preview(Path folder, Consumer<String> openLink) {
        this.folder = folder;
        this.openLink = openLink;
        view.setContextMenuEnabled(false);
        view.getEngine().getLoadWorker().stateProperty().addListener((o, before, now) -> {
            if (now == Worker.State.SUCCEEDED) {
                ((EventTarget) view.getEngine().getDocument()).addEventListener("click", this::clicked, true);
                show();
            }
        });
    }

    WebView view() { return view; }

    void style(boolean dark, int fontSize) {
        String colours = dark ? "--fg:#e6edf3;--bg:#0d1117;--soft:#161b22;--line:#3d444d;--link:#58a6ff;--muted:#9198a1"
                : "--fg:#1f2328;--bg:#ffffff;--soft:#f6f8fa;--line:#d1d9e0;--link:#0969da;--muted:#59636e";
        String page = """
                <!DOCTYPE html><html><head><meta charset="utf-8">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src file: data:; style-src 'unsafe-inline'">
                <base href="%s"><style>
                :root{%s}
                body{margin:0;padding:20px 28px 48px;background:var(--bg);color:var(--fg);font:%dpx/1.6 "Segoe UI","Nirmala UI",system-ui,sans-serif;overflow-wrap:break-word}
                #c{max-width:46em;margin:0 auto}
                h1,h2{border-bottom:1px solid var(--line);padding-bottom:.25em} h1{font-size:1.8em;margin-top:.2em} h2{font-size:1.4em}
                a{color:var(--link)} img{max-width:100%%} hr{border:0;border-top:1px solid var(--line)}
                code,pre{font-family:Consolas,"DejaVu Sans Mono",monospace;font-size:.92em;background:var(--soft);border-radius:5px}
                code{padding:.15em .35em} pre{padding:12px 14px;overflow-x:auto} pre code{padding:0}
                table{border-collapse:collapse} th,td{border:1px solid var(--line);padding:6px 12px} th{background:var(--soft)}
                blockquote{margin-left:0;padding-left:1em;border-left:4px solid var(--line);color:var(--muted)}
                </style></head><body><div id="c"></div></body></html>
                """.formatted(folder.toUri().toASCIIString(), colours, fontSize);
        // Loaded from a file, because a page loaded from a string may not show local images.
        Dialogs.attempt("The preview could not be shown", () -> {
            Path shell = Files.createTempFile("sudasa-preview-", ".html");
            shell.toFile().deleteOnExit();
            Files.writeString(shell, page);
            view.getEngine().load(shell.toUri().toString());
        });
    }

    void update(String markdown) {
        html = RENDERER.toHtml(markdown);
        show();
    }

    /** Replaces the content in place, so the scroll position stays while the user types. */
    private void show() {
        if (view.getEngine().getLoadWorker().getState() != Worker.State.SUCCEEDED) return;
        ((JSObject) view.getEngine().getDocument().getElementById("c")).setMember("innerHTML", html);
    }

    private void clicked(org.w3c.dom.events.Event event) {
        for (Node n = (Node) event.getTarget(); n != null; n = n.getParentNode()) {
            if (n instanceof Element e && "a".equalsIgnoreCase(e.getTagName())) {
                event.preventDefault();
                openLink.accept(e.getAttribute("href"));
                return;
            }
        }
    }
}
