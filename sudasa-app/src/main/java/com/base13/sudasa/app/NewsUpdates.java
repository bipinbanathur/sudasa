package com.base13.sudasa.app;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings.NewsTiming;
import com.base13.sudasa.core.news.NewsService;

/** Collects news in the background, when asked or at the times chosen in Settings. Used on the JavaFX thread only. */
final class NewsUpdates {

    private static final Logger LOG = Logger.getLogger(NewsUpdates.class.getName());
    private static final Duration REPEAT = Duration.ofHours(3);

    private record Outcome(NewsService.Collected collected, Node brief) { }

    private final MainWindow window;
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("");
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper();
    private final Timeline timer = new Timeline(new KeyFrame(javafx.util.Duration.minutes(10), e -> repeat()));
    private Instant last = Instant.EPOCH;

    NewsUpdates(MainWindow window) {
        this.window = window;
        timer.setCycleCount(Animation.INDEFINITE);
    }

    ReadOnlyStringProperty status() { return status.getReadOnlyProperty(); }
    ReadOnlyBooleanProperty running() { return running.getReadOnlyProperty(); }

    /** Called when the window opens. Contacts nobody unless the user chose that in Settings. */
    void begin() {
        timer.play();
        Dialogs.attempt("The news settings could not be read", () -> {
            if (window.context().settings().newsTiming() != NewsTiming.ASK) collect();
        });
    }

    void end() { timer.stop(); }

    private void repeat() {
        try {
            if (window.context().settings().newsTiming() == NewsTiming.REPEAT && Duration.between(last, Instant.now()).compareTo(REPEAT) >= 0) collect();
        } catch (java.sql.SQLException e) {
            LOG.log(Level.WARNING, "The news settings could not be read", e);
        }
    }

    void collect() {
        if (running.get()) return;
        last = Instant.now();
        NewsService news = window.context().news();
        var settings = window.context().settings();
        Task<Outcome> task = new Task<>() {
            @Override protected Outcome call() throws Exception {
                updateMessage("Collecting news…");
                var collected = news.collect((done, total, source) -> updateMessage("Reading " + source + " (" + (done + 1) + " of " + total + ")"));
                Node brief = null;
                if (!collected.stopped() && settings.newsAutoBrief() && news.briefToday().isEmpty() && !news.stories(null, Duration.ofDays(1)).isEmpty()) {
                    brief = news.saveBrief(news.brief(LocalDate.now(), settings.storiesPerTopic()));
                }
                return new Outcome(collected, brief);
            }
        };
        status.bind(task.messageProperty());
        task.setOnSucceeded(e -> {
            var c = task.getValue().collected();
            if (task.getValue().brief() != null) window.tree().refresh();
            String found = c.sources() == 0 ? "You have no news sources yet. Add some in Settings, under News."
                    : c.added() == 0 ? "No new reports" : c.added() == 1 ? "1 new report" : c.added() + " new reports";
            finished(found + (c.problems().isEmpty() ? "" : ". Not read: " + String.join(" ", c.problems())));
        });
        task.setOnFailed(e -> {
            LOG.log(Level.WARNING, "News could not be collected", task.getException());
            finished("News could not be collected: " + task.getException().getMessage());
        });
        running.set(true);
        window.start("news", task);
    }

    /** Asks what to follow and adds it. */
    void follow(boolean asPlace) {
        TextField name = new TextField();
        name.setPrefColumnCount(30);
        name.setPromptText(asPlace ? "Such as Kerala or Japan" : "Such as Taxation or Cricket");
        CheckBox place = new CheckBox("This is a place");
        place.setSelected(asPlace);
        TextField words = new TextField();
        words.setPromptText(asPlace ? "Such as Kochi, Thrissur, Malayalam" : "Such as GST, income tax, customs duty");
        CheckBox bing = new CheckBox("Also look for it on Bing News, for reports from many publishers");
        Label note = new Label("Without this, SuDasa looks in the sources you added. With it, Microsoft's Bing News gets these words each time news is collected.");
        note.setWrapText(true);
        note.setMaxWidth(460);
        note.getStyleClass().addAll("text-small", "text-muted");
        VBox box = new VBox(10, new Label("Name"), name, place, new Label("Tags that belong to it, separated by commas. Without any, its name is looked for."), words, bing, note);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("SuDasa");
        dialog.setHeaderText("New news category");
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        javafx.application.Platform.runLater(name::requestFocus);
        if (dialog.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
        Dialogs.attempt("It was not added", () -> {
            Node made = window.context().news().addTopic(name.getText(), place.isSelected(), words.getText());
            window.tree().refresh();
            if (bing.isSelected()) search(made);
            else window.newsChanged();
            window.newsChanged();
            window.status("Added. Put websites in " + made.title() + " in Settings, under News.");
        });
    }

    /** Adds a Bing News search for a topic as one of its sources. Only after the user chose it. */
    void search(Node topic) {
        NewsService news = window.context().news();
        Dialogs.attempt("The search was not added", () -> {
            String address = news.searchAddress(topic);
            Task<Void> task = new Task<>() {
                @Override protected Void call() throws Exception {
                    news.addSource(address, "Bing News: " + topic.title(), topic.id());
                    return null;
                }
            };
            task.setOnSucceeded(e -> {
                window.status("Bing News is now a source for " + topic.title());
                window.newsChanged();
            });
            task.setOnFailed(e -> {
                window.newsChanged();
                Dialogs.error("Bing News was not added", task.getException());
            });
            window.status("Asking Bing News…");
            window.start("news-search", task);
        });
    }

    private void finished(String message) {
        status.unbind();
        status.set(message);
        running.set(false);
        window.newsChanged();
    }
}
