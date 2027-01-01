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

    private void finished(String message) {
        status.unbind();
        status.set(message);
        running.set(false);
        window.newsChanged();
    }
}
