package com.base13.sudasa.app;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Shows the pages of a PDF below each other. Pages are drawn when they come into view, away from the window. */
final class PdfView {

    private static final Logger LOG = Logger.getLogger(PdfView.class.getName());
    private static final int KEPT = 10;

    private record Size(double width, double height) { }
    private record Drawn(int page, int width) { }

    private final BorderPane root = new BorderPane();
    private final ListView<Integer> pages = new ListView<>();
    private final Label total = new Label();
    private final TextField go = new TextField("1");
    /** The document is opened, drawn and closed only here, one thing at a time. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> Thread.ofPlatform().daemon().name("pdf").unstarted(r));
    private final Map<Drawn, Image> images = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;
        @Override protected boolean removeEldestEntry(Map.Entry<Drawn, Image> e) { return size() > KEPT; }
    };
    /** What a visible page still waits for. */
    private final Map<Integer, Drawn> wanted = new ConcurrentHashMap<>();
    private volatile boolean closed;
    private PDDocument document;
    private Size[] sizes = {};
    /** Times the width that fits. */
    private double zoom = 1;

    PdfView(Path file) {
        pages.setCellFactory(v -> new PageCell());
        pages.setPlaceholder(new Label("Opening…"));
        pages.getStyleClass().add("pdf-pages");
        pages.widthProperty().addListener((o, a, b) -> pages.refresh());
        pages.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (!e.isShortcutDown()) return;
            e.consume();
            zoom(e.getDeltaY() > 0 ? 1.1 : 1 / 1.1);
        });
        go.setPrefColumnCount(4);
        go.setOnAction(e -> {
            try {
                pages.scrollTo(Math.clamp(Integer.parseInt(go.getText().strip()) - 1, 0, Math.max(0, sizes.length - 1)));
            } catch (NumberFormatException x) {
                go.setText("1");
            }
        });
        HBox bar = new HBox(8, new Label("Page"), go, total, button("−", () -> zoom(1 / 1.25)), button("+", () -> zoom(1.25)), button("Fit width", () -> {
            zoom = 1;
            pages.refresh();
        }));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 16, 8, 16));
        root.setTop(bar);
        root.setCenter(pages);
        worker.execute(() -> open(file));
    }

    BorderPane root() { return root; }
    int pageCount() { return sizes.length; }
    int drawnPages() { return images.size(); }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    private void open(Path file) {
        try {
            document = Loader.loadPDF(file.toFile());
            Size[] found = new Size[document.getNumberOfPages()];
            for (int i = 0; i < found.length; i++) {
                PDPage p = document.getPage(i);
                boolean turned = p.getRotation() % 180 != 0;
                double w = p.getCropBox().getWidth();
                double h = p.getCropBox().getHeight();
                found[i] = turned ? new Size(h, w) : new Size(w, h);
            }
            Platform.runLater(() -> {
                sizes = found;
                total.setText("of " + found.length);
                pages.getItems().setAll(IntStream.range(0, found.length).boxed().toList());
            });
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "A PDF could not be opened", e);
            String why = e instanceof InvalidPasswordException ? "This PDF needs a password. Open it in its own program." : "This PDF could not be read. It may be damaged. Try its own program.";
            Platform.runLater(() -> pages.setPlaceholder(new Label(why)));
        }
    }

    private void zoom(double by) {
        zoom = Math.clamp(zoom * by, 0.3, 4);
        pages.refresh();
    }

    private double width(int page) {
        double widest = 1;
        for (Size s : sizes) widest = Math.max(widest, s.width());
        return Math.max(120, (pages.getWidth() - 48) * zoom * sizes[page].width() / widest);
    }

    private double sharpness() { return root.getScene() == null || root.getScene().getWindow() == null ? 1 : root.getScene().getWindow().getOutputScaleX(); }

    /** Draws a page and shows it if it is still in view at the same size. */
    private void draw(Drawn what, float scale) {
        if (closed || document == null || !what.equals(wanted.get(what.page()))) return;
        try {
            BufferedImage drawn = new PDFRenderer(document).renderImage(what.page(), scale, ImageType.RGB);
            int w = drawn.getWidth();
            int h = drawn.getHeight();
            WritableImage image = new WritableImage(w, h);
            int[] row = new int[w];
            for (int y = 0; y < h; y++) {
                drawn.getRGB(0, y, w, 1, row, 0, w);
                image.getPixelWriter().setPixels(0, y, w, 1, PixelFormat.getIntArgbInstance(), row, 0, w);
            }
            Platform.runLater(() -> {
                images.put(what, image);
                if (wanted.remove(what.page(), what)) pages.refresh();
            });
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            LOG.log(Level.WARNING, "A page could not be drawn", e);
            wanted.remove(what.page(), what);
        }
    }

    void close() {
        closed = true;
        worker.execute(() -> {
            try {
                if (document != null) document.close();
            } catch (IOException e) {
                LOG.log(Level.WARNING, "A PDF could not be closed", e);
            }
        });
        worker.shutdown();
    }

    private final class PageCell extends ListCell<Integer> {
        private final ImageView view = new ImageView();
        private final StackPane paper = new StackPane(view);
        private int asked = -1;

        PageCell() {
            paper.getStyleClass().add("pdf-page");
            setAlignment(Pos.CENTER);
            setPadding(new Insets(6));
        }

        @Override protected void updateItem(Integer page, boolean empty) {
            super.updateItem(page, empty);
            if (asked >= 0 && (empty || page == null || page != asked)) wanted.remove(asked);
            asked = -1;
            if (empty || page == null || page >= sizes.length) {
                setGraphic(null);
                return;
            }
            double w = width(page);
            double h = w * sizes[page].height() / sizes[page].width();
            paper.setMinSize(w, h);
            paper.setPrefSize(w, h);
            paper.setMaxSize(w, h);
            view.setFitWidth(w);
            view.setFitHeight(h);
            setGraphic(paper);
            Drawn what = new Drawn(page, (int) Math.round(w * sharpness()));
            Image ready = images.get(what);
            view.setImage(ready);
            if (ready == null && !closed) {
                asked = page;
                if (!what.equals(wanted.put(page, what))) worker.execute(() -> draw(what, (float) (what.width() / sizes[page].width())));
            }
        }
    }
}
