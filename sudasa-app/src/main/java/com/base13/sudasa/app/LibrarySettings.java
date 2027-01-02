package com.base13.sudasa.app;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.library.ReferenceService.Category;
import com.base13.sudasa.core.study.StudyService;

/** The Reference and Learning pages in Settings: categories or domains, each with a folder. */
final class LibrarySettings {

    private static final String FILES = "The folder, with everything inside it, opens in the tree on the left. Its PDF, Markdown and HTML files open on the right. "
            + "SuDasa changes a Markdown or HTML file only when you write in it, and keeps a copy of how it was before.";

    private final MainWindow window;
    private final List<Dialogs.Action> lists = new java.util.ArrayList<>();

    LibrarySettings(MainWindow window) { this.window = window; }

    /** Shows what was changed elsewhere. */
    void refresh() { lists.forEach(l -> Dialogs.attempt("The list could not be loaded", l)); }

    VBox reference() throws Exception {
        TableView<Category> table = table("Category", Category::name, c -> c.folder().toString(), "No categories yet");
        Dialogs.Action reload = () -> table.getItems().setAll(window.context().reference().categories());
        reload.run();
        lists.add(reload);
        Button add = SettingsPage.button("Add category…", () -> folder(table, "Folder of the new category").ifPresent(f -> name("Name of the category", name(f)).ifPresent(n ->
                store("The category was not added", reload, () -> window.context().reference().save(new Category(0, n, f))))));
        Button rename = forChosen(table, "Rename…", c -> name("Rename " + c.name(), c.name()).ifPresent(n ->
                store("The category was not renamed", reload, () -> window.context().reference().save(new Category(c.id(), n, c.folder())))));
        Button change = forChosen(table, "Change folder…", c -> folder(table, "Folder of " + c.name()).ifPresent(f ->
                store("The folder was not changed", reload, () -> window.context().reference().save(new Category(c.id(), c.name(), f)))));
        Button remove = forChosen(table, "Remove…", c -> {
            if (Dialogs.confirm("Remove " + c.name() + "?", "It leaves the tree. The folder and its files stay on your computer as they are.", "Remove")) {
                store("The category was not removed", reload, () -> window.context().reference().remove(c));
            }
        });
        return new VBox(12, SettingsPage.note("Add a category for each folder of documents you want at hand. " + FILES), table, new FlowPane(8, 8, add, rename, change, remove));
    }

    VBox learning() throws Exception {
        StudyService studies = window.context().studies();
        Function<Node, String> folders = n -> {
            try {
                return studies.folders(n).stream().map(Path::toString).collect(Collectors.joining(", "));
            } catch (java.sql.SQLException e) {
                return "";
            }
        };
        TableView<Node> table = table("Domain", Node::title, folders, "No domains yet");
        Dialogs.Action reload = () -> {
            java.util.ArrayList<Node> domains = new java.util.ArrayList<>();
            for (Node n : window.context().workspace().all()) if (studies.level(n) == StudyService.Level.DOMAIN) domains.add(n);
            table.getItems().setAll(domains);
        };
        reload.run();
        lists.add(reload);
        Button add = SettingsPage.button("Add domain…", () -> folder(table, "Folder of the new domain").ifPresent(f -> name("Name of the domain", name(f)).ifPresent(n ->
                store("The domain was not added", reload, () -> studies.link(studies.add(null, StudyService.Level.DOMAIN, n), f.toString())))));
        Button rename = forChosen(table, "Rename…", d -> name("Rename " + d.title(), d.title()).ifPresent(n ->
                store("The domain was not renamed", reload, () -> window.context().workspace().rename(d, n))));
        Button change = forChosen(table, "Choose folder…", d -> folder(table, "Folder of " + d.title()).ifPresent(f ->
                store("The folder was not changed", reload, () -> {
                    List<Path> before = studies.folders(d);
                    studies.link(d, f.toString());
                    for (Path old : before) if (!old.equals(f)) studies.unlink(d, old);
                })));
        Button remove = forChosen(table, "Remove…", d -> {
            if (Dialogs.confirm("Remove " + d.title() + "?", "It leaves the tree, with its questions and notes. You can bring it back under Deleted items. The folder and its files stay as they are.", "Remove")) {
                store("The domain was not removed", reload, () -> window.context().workspace().delete(d));
            }
        });
        return new VBox(12, SettingsPage.note("Add a domain for each subject you learn, with the folder that holds its documents. " + FILES), table, new FlowPane(8, 8, add, rename, change, remove));
    }

    private static <T> TableView<T> table(String name, Function<T, String> title, Function<T, String> folder, String empty) {
        TableView<T> table = new TableView<>();
        table.setPrefHeight(280);
        table.setPlaceholder(new Label(empty));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().setAll(List.of(column(name, 220, title), column("Folder", 460, folder)));
        return table;
    }

    static <T> TableColumn<T, String> column(String name, double width, Function<T, String> value) {
        TableColumn<T, String> c = new TableColumn<>(name);
        c.setCellValueFactory(f -> new ReadOnlyStringWrapper(value.apply(f.getValue())));
        c.setPrefWidth(width);
        return c;
    }

    static <T> Button forChosen(TableView<T> table, String text, Consumer<T> action) {
        Button b = SettingsPage.button(text, () -> action.accept(table.getSelectionModel().getSelectedItem()));
        b.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        return b;
    }

    private void store(String failure, Dialogs.Action reload, Dialogs.Action change) {
        Dialogs.attempt(failure, () -> {
            change.run();
            reload.run();
            window.tree().refresh();
            window.knowledge().start();
        });
    }

    private static String name(Path folder) { return folder.getFileName() == null ? folder.toString() : folder.getFileName().toString(); }

    private static java.util.Optional<String> name(String question, String current) { return Dialogs.ask(question, current); }

    private static java.util.Optional<Path> folder(TableView<?> table, String title) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        java.io.File chosen = chooser.showDialog(table.getScene().getWindow());
        return chosen == null ? java.util.Optional.empty() : java.util.Optional.of(chosen.toPath());
    }
}
