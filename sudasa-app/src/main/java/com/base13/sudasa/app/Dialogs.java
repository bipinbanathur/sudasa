package com.base13.sudasa.app;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.Region;

final class Dialogs {

    @FunctionalInterface interface Action { void run() throws Exception; }

    private static final Logger LOG = Logger.getLogger(Dialogs.class.getName());

    private Dialogs() { }

    /** Runs a user action and explains a failure instead of losing it. */
    static boolean attempt(String failure, Action action) {
        try {
            action.run();
            return true;
        } catch (IllegalArgumentException e) {
            error(failure, e);
        } catch (Exception e) {
            LOG.log(Level.WARNING, failure, e);
            error(failure, e);
        }
        return false;
    }

    static void error(String header, Throwable e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        show(new Alert(Alert.AlertType.ERROR), header, message);
    }

    static void info(String header, String message) { show(new Alert(Alert.AlertType.INFORMATION), header, message); }

    private static void show(Alert alert, String header, String message) {
        fill(alert, header, message);
        alert.showAndWait();
    }

    private static void fill(Alert alert, String header, String message) {
        alert.setTitle("SuDasa");
        alert.setHeaderText(header);
        Label text = new Label(message);
        text.setWrapText(true);
        text.setMaxWidth(460);
        text.setMinHeight(Region.USE_PREF_SIZE);
        alert.getDialogPane().setContent(text);
    }

    static boolean confirm(String header, String message, String action) {
        ButtonType yes = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "", yes, ButtonType.CANCEL);
        fill(alert, header, message);
        return alert.showAndWait().filter(yes::equals).isPresent();
    }

    static Optional<String> ask(String header, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle("SuDasa");
        dialog.setHeaderText(header);
        dialog.setGraphic(null);
        dialog.getEditor().setPrefColumnCount(28);
        return dialog.showAndWait();
    }
}
