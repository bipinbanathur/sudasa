package com.base13.sudasa.app;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.PlanService.Option;

/** The Projects page in Settings: categories, types and the currency. */
final class ProjectSettings {

    private final MainWindow window;

    ProjectSettings(MainWindow window) { this.window = window; }

    private PlanService plans() { return window.context().plans(); }

    VBox content() throws Exception {
        TextField currency = new TextField(window.context().settings().currency());
        currency.setPrefColumnCount(5);
        Runnable save = () -> Dialogs.attempt("The currency was not saved", () -> {
            try {
                window.context().settings().currency(currency.getText());
            } finally {
                currency.setText(window.context().settings().currency());
            }
        });
        currency.setOnAction(e -> save.run());
        currency.focusedProperty().addListener((o, was, is) -> { if (!is) save.run(); });
        HBox money = new HBox(12, new Label("Currency sign for expenses"), currency);
        money.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return new VBox(12, NewsSettings.heading("Categories"), SettingsPage.note("Projects are listed in these categories in the tree. Tasks can have one too."), categories(),
                new HBox(32, options("Project types", "type", Option.PROJECT), options("Contact types", "type", Option.CONTACT)), money);
    }

    private VBox options(String title, String what, Option kind) throws Exception {
        ListView<String> list = new ListView<>();
        list.setPrefSize(300, 170);
        Dialogs.Action reload = () -> list.getItems().setAll(plans().options(kind));
        reload.run();
        Button add = SettingsPage.button("Add…", () -> Dialogs.ask("New " + what, "").ifPresent(n -> store("The type was not added", reload, () -> plans().addOption(kind, n))));
        Button rename = SettingsPage.button("Rename…", () -> {
            String old = list.getSelectionModel().getSelectedItem();
            Dialogs.ask("Rename " + old, old).ifPresent(n -> store("The type was not renamed", reload, () -> plans().renameOption(kind, old, n)));
        });
        Button remove = SettingsPage.button("Remove…", () -> {
            String old = list.getSelectionModel().getSelectedItem();
            if (Dialogs.confirm("Remove " + old + "?", "It is no longer offered. Where it is used already, it stays.", "Remove")) {
                store("The type was not removed", reload, () -> plans().removeOption(kind, old));
            }
        });
        for (Button b : new Button[] {rename, remove}) b.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        return new VBox(8, NewsSettings.heading(title), list, new HBox(8, add, rename, remove));
    }

    private void store(String failure, Dialogs.Action reload, Dialogs.Action change) {
        Dialogs.attempt(failure, () -> {
            change.run();
            reload.run();
            window.tree().refresh();
        });
    }

    private VBox categories() throws Exception {
        ListView<PlanService.Category> list = new ListView<>();
        list.setPrefHeight(200);
        list.setPlaceholder(new Label("No categories"));
        Dialogs.Action reload = () -> list.getItems().setAll(plans().categories());
        reload.run();
        Button add = SettingsPage.button("Add category…", () -> Dialogs.ask("Name of the new category", "").ifPresent(name ->
                Dialogs.attempt("The category was not added", () -> {
                    plans().addCategory(null, name);
                    reload.run();
                    window.tree().refresh();
                })));
        Button inside = SettingsPage.button("Add sub-category…", () -> {
            var parent = list.getSelectionModel().getSelectedItem();
            Dialogs.ask("New sub-category in " + parent.path().split(" › ")[0], "").ifPresent(name ->
                    Dialogs.attempt("The sub-category was not added", () -> {
                        plans().addCategory(parent, name);
                        reload.run();
                        window.tree().refresh();
                    }));
        });
        Button rename = SettingsPage.button("Rename…", () -> {
            var chosen = list.getSelectionModel().getSelectedItem();
            Dialogs.ask("Rename " + chosen.path(), chosen.name()).ifPresent(name ->
                    Dialogs.attempt("The category was not renamed", () -> {
                        plans().renameCategory(chosen, name);
                        reload.run();
                        window.tree().refresh();
                    }));
        });
        Button delete = SettingsPage.button("Delete…", () -> {
            var chosen = list.getSelectionModel().getSelectedItem();
            if (Dialogs.confirm("Delete " + chosen.path() + "?", chosen.parentId() == null
                    ? "Its sub-categories go too. The projects and tasks in it are kept, without a category. This can't be undone."
                    : "The projects and tasks in it move to the category above. This can't be undone.", "Delete")) {
                Dialogs.attempt("The category was not deleted", () -> {
                    plans().deleteCategory(chosen);
                    reload.run();
                    window.tree().refresh();
                });
            }
        });
        for (Button b : new Button[] {inside, rename, delete}) b.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        return new VBox(12, list, new FlowPane(8, 8, add, inside, rename, delete));
    }
}
