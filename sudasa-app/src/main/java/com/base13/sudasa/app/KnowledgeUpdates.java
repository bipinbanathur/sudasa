package com.base13.sudasa.app;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import com.base13.sudasa.core.Settings;
import com.base13.sudasa.core.knowledge.KnowledgeBase;

/** Reads the study folders in the background and reports how far it is. Used on the JavaFX thread only. */
final class KnowledgeUpdates {

    private static final Logger LOG = Logger.getLogger(KnowledgeUpdates.class.getName());

    private final MainWindow window;
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("");
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper();
    private Thread worker;
    private boolean again;

    KnowledgeUpdates(MainWindow window) { this.window = window; }

    ReadOnlyStringProperty status() { return status.getReadOnlyProperty(); }
    ReadOnlyBooleanProperty running() { return running.getReadOnlyProperty(); }

    /** Starts an update. If one is running, it is stopped and a new one follows, because the folders may have changed. */
    void start() {
        if (running.get()) {
            again = true;
            worker.interrupt();
            return;
        }
        Dialogs.attempt("The study folders could not be read", () -> {
            List<Path> folders = window.context().settings().knowledgeFolders().stream().map(Settings.KnowledgeFolder::path).map(Path::of).toList();
            KnowledgeBase knowledge = window.context().knowledge();
            Task<KnowledgeBase.Summary> task = new Task<>() {
                @Override protected KnowledgeBase.Summary call() throws Exception {
                    updateMessage("Looking for new documents…");
                    return knowledge.update(folders, (done, total, file) -> updateMessage("Reading " + (done + 1) + " of " + total + ": " + file));
                }
            };
            status.bind(task.messageProperty());
            task.setOnSucceeded(e -> finished(result(task.getValue())));
            task.setOnFailed(e -> {
                LOG.log(Level.WARNING, "The study folders could not be read", task.getException());
                finished("Your study folders could not be read: " + task.getException().getMessage());
            });
            running.set(true);
            worker = window.start("knowledge", task);
        });
    }

    private void finished(String message) {
        status.unbind();
        status.set(message);
        running.set(false);
        if (again) {
            again = false;
            start();
        }
    }

    private String result(KnowledgeBase.Summary summary) {
        try {
            var totals = window.context().knowledge().totals();
            StringBuilder text = new StringBuilder();
            if (!summary.missingFolders().isEmpty()) text.append("Not found: ").append(summary.missingFolders().getFirst()).append(". ");
            if (totals.documents() > 0) text.append(String.format(Locale.ENGLISH, totals.documents() == 1 ? "%d document ready to search" : "%,d documents ready to search", totals.documents()));
            return text.toString();
        } catch (java.sql.SQLException e) {
            return "";
        }
    }
}
