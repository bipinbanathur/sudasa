package com.base13.sudasa.app;

import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.concurrent.Task;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import com.base13.sudasa.core.Settings.AiChoice;
import com.base13.sudasa.core.ai.AiReply;
import com.base13.sudasa.core.ai.AiRequest;
import com.base13.sudasa.core.ai.AiService;
import com.base13.sudasa.core.study.StudyService;

/** Asks the AI for one piece of text at a time, only after the user has agreed to what is sent. Used on the JavaFX thread. */
final class AiWork {

    private record Written(String text, String by) { }

    private final MainWindow window;
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper();
    private Thread worker;

    AiWork(MainWindow window) { this.window = window; }

    ReadOnlyBooleanProperty running() { return running.getReadOnlyProperty(); }

    void stop() { if (worker != null) worker.interrupt(); }

    /** {@code done} gets the text and who wrote it. */
    void ask(String what, Callable<AiRequest> build, BiConsumer<String, String> done) {
        if (running.get()) {
            Dialogs.info("The AI is still writing", "Wait until it has finished, or stop it at the bottom of the window.");
            return;
        }
        Dialogs.attempt("Nothing was sent", () -> {
            AiService ai = window.context().ai();
            String missing = ai.missing();
            if (missing != null) {
                if (Dialogs.confirm(missing, "You can also choose Use my own chat, which needs no key.", "Open Settings")) window.openSettings().select("AI");
                return;
            }
            AiChoice choice = window.context().settings().aiChoice();
            String model = window.context().settings().aiModel(choice);
            AiRequest request = build.call();
            String who = choice == AiChoice.LOCAL ? "the model on this computer" : choice.toString();
            if (!Dialogs.confirm("Ask " + who + "?", what + " and your instructions are sent: " + ai.estimate(request) + ".", "Ask")) return;
            send(ai, request, choice, model, done);
        });
    }

    void send(AiService ai, AiRequest request, AiChoice choice, String model, BiConsumer<String, String> done) {
        StringBuffer received = new StringBuffer();
        Task<Written> task = new Task<>() {
            @Override protected Written call() throws Exception {
                try {
                    AiReply reply = ai.ask(request, received::append, () -> Thread.currentThread().isInterrupted());
                    return new Written(reply.text() + (reply.complete() ? "" : "\n\n*The text was cut off because it became too long.*"), by(choice, reply.model()));
                } catch (java.io.IOException e) {
                    boolean wanted = Thread.interrupted();
                    // What has arrived is already paid for, so it is kept.
                    if (!received.toString().isBlank()) return new Written(received + "\n\n*This text stopped before the end.*", by(choice, model));
                    if (wanted) return null;
                    throw e;
                }
            }
        };
        task.setOnSucceeded(e -> {
            running.set(false);
            Written w = task.getValue();
            window.status(w == null ? "Stopped" : "The text is ready");
            if (w != null) done.accept(w.text(), w.by());
        });
        task.setOnFailed(e -> {
            running.set(false);
            window.status("No text");
            Dialogs.error("There is no text", task.getException());
        });
        running.set(true);
        window.status("The AI is writing…");
        worker = window.start("write", task);
    }

    private static String by(AiChoice choice, String model) { return choice == AiChoice.LOCAL ? model + " on this computer" : choice + " (" + model + ")"; }

    /** For people who use Claude or ChatGPT in the browser: no key and no extra cost. */
    void copy(Callable<AiRequest> build) {
        Dialogs.attempt("The text was not copied", () -> {
            toClipboard(StudyService.asText(build.call()));
            window.status("Copied. Paste it into Claude or ChatGPT, copy the answer, then choose Paste the answer.");
        });
    }

    void paste(Callable<AiRequest> build, BiConsumer<String, String> done) {
        Dialogs.attempt("The answer was not added", () -> {
            String text = Clipboard.getSystemClipboard().getString();
            if (text == null || text.isBlank()) throw new IllegalArgumentException("Copy the answer first, then try again.");
            if (text.strip().equals(StudyService.asText(build.call()).strip())) {
                throw new IllegalArgumentException("The copied text is still the question. Copy the answer first, then try again.");
            }
            done.accept(text, "an AI chat, pasted by you");
        });
    }

    static void toClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
