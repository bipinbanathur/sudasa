package sudasa.app;

import java.io.File;
import java.nio.file.Path;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;
import sudasa.core.InstructionFiles;
import sudasa.core.Node;
import sudasa.core.PlanItem;
import sudasa.core.PlanService;
import sudasa.core.Settings;

final class SettingsPage {

    private final MainWindow window;
    private final TabPane root = new TabPane();

    SettingsPage(MainWindow window) {
        this.window = window;
        root.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Dialogs.attempt("The settings could not be loaded", () -> root.getTabs().addAll(
                page("General", general()), page("Knowledge base", knowledge()), page("Instructions", instructions()),
                page("Plan categories", categories()), page("Output folders", outputs()), page("Backup", backup()), page("Deleted items", deleted())));
    }

    TabPane root() { return root; }

    private Settings settings() { return window.context().settings(); }

    private static Tab page(String title, VBox content) {
        content.setPadding(new Insets(20));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        return new Tab(title, scroll);
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(720);
        label.getStyleClass().add("text-muted");
        return label;
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static <T> ChoiceBox<T> choice(T[] values, T current, java.util.function.Function<T, String> label,
                                           java.util.function.Consumer<T> changed) {
        ChoiceBox<T> box = new ChoiceBox<>();
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T v) { return v == null ? "" : label.apply(v); }
            @Override public T fromString(String s) { return null; }
        });
        box.getItems().setAll(values);
        box.setValue(current);
        box.valueProperty().addListener((o, a, b) -> changed.accept(b));
        return box;
    }

    private String chooseFolder(String title) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        File chosen = chooser.showDialog(root.getScene().getWindow());
        return chosen == null ? null : chosen.getPath();
    }

    private VBox general() throws Exception {
        GridPane grid = new GridPane(16, 12);
        grid.addRow(0, new Label("Theme"), choice(Settings.Theme.values(), settings().theme(),
                t -> t == Settings.Theme.DARK ? "Dark" : "Light", t -> save(() -> settings().theme(t))));
        Spinner<Integer> size = new Spinner<>(Settings.MIN_FONT, Settings.MAX_FONT, settings().fontSize());
        size.valueProperty().addListener((o, a, b) -> save(() -> settings().fontSize(b)));
        grid.addRow(1, new Label("Text size"), size);
        grid.addRow(2, new Label("Open documents in"), choice(Settings.ViewMode.values(), settings().viewMode(), m -> switch (m) {
            case READ -> "Read view";
            case SPLIT -> "Split view";
            case EDIT -> "Write view";
        }, m -> save(() -> settings().viewMode(m))));
        TextField home = new TextField(window.context().paths().home().toString());
        home.setEditable(false);
        home.setPrefColumnCount(36);
        grid.addRow(3, new Label("Your data is in"), home);
        return new VBox(16, grid, note("Changes here are saved straight away. All data stays on this computer."));
    }

    private void save(Dialogs.Action action) {
        if (Dialogs.attempt("The setting was not saved", action)) window.applyAppearance();
    }

    private VBox knowledge() throws Exception {
        ListView<Settings.KnowledgeFolder> list = new ListView<>();
        list.setId("knowledge-folders");
        list.setPrefHeight(260);
        list.setPlaceholder(new Label("No folders yet"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Settings.KnowledgeFolder f, boolean empty) {
                super.updateItem(f, empty);
                setText(empty || f == null ? null : f.label() + "   " + f.path());
            }
        });
        list.getItems().setAll(settings().knowledgeFolders());
        Button add = button("Add folder…", () -> {
            String folder = chooseFolder("Choose a knowledge base folder");
            if (folder != null) addKnowledgeFolder(list, folder);
        });
        add.setDefaultButton(false);
        Button remove = button("Remove from list", () -> {
            var chosen = list.getSelectionModel().getSelectedItem();
            if (chosen != null) Dialogs.attempt("The folder was not removed", () -> {
                settings().removeKnowledgeFolder(chosen.path());
                list.getItems().setAll(settings().knowledgeFolders());
            });
        });
        remove.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        return new VBox(12, note("Folders that hold your study material. SuDasa reads them where they are and never changes them. "
                + "Searching and teaching from these folders comes with the Studies step; for now SuDasa remembers your choices."),
                list, new HBox(8, add, remove));
    }

    void addKnowledgeFolder(ListView<Settings.KnowledgeFolder> list, String folder) {
        Dialogs.attempt("The folder was not added", () -> {
            settings().addKnowledgeFolder(folder);
            list.getItems().setAll(settings().knowledgeFolders());
        });
    }

    private VBox instructions() throws Exception {
        ListView<InstructionFiles.Entry> list = new ListView<>();
        list.setPrefHeight(260);
        list.getItems().setAll(window.context().instructions().list());
        list.setOnMouseClicked(e -> { if (e.getClickCount() == 2) edit(list); });
        Button edit = button("Edit", () -> edit(list));
        edit.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        Button add = button("Add a subject…", () -> Dialogs.ask("Subject of the new skill", "").ifPresent(name ->
                Dialogs.attempt("The skill was not added", () -> {
                    InstructionFiles.Entry entry = window.context().instructions().addSkill(name);
                    list.getItems().setAll(window.context().instructions().list());
                    window.openInstruction(entry);
                })));
        return new VBox(12, note("CLAUDE.md and AGENTS.md hold general rules for the AI. Each skill says how to teach one subject, "
                + "for example more case law and Acts for law. SuDasa does not call any AI yet; these files are used once the Studies step adds it."),
                list, new HBox(8, edit, add));
    }

    private void edit(ListView<InstructionFiles.Entry> list) {
        var entry = list.getSelectionModel().getSelectedItem();
        if (entry != null) window.openInstruction(entry);
    }

    private VBox outputs() throws Exception {
        GridPane grid = new GridPane(12, 12);
        int row = 0;
        for (Settings.Platform platform : Settings.Platform.values()) {
            TextField field = new TextField(settings().outputFolder(platform));
            field.setEditable(false);
            field.setPromptText("Not chosen");
            field.setPrefColumnCount(36);
            GridPane.setHgrow(field, Priority.SOMETIMES);
            Button choose = button("Choose…", () -> {
                String folder = chooseFolder("Folder for " + platform.label());
                if (folder != null) setOutput(platform, folder, field);
            });
            grid.addRow(row++, new Label(platform.label()), field, choose, button("Clear", () -> setOutput(platform, "", field)));
        }
        return new VBox(16, note("Where finished posts are saved, ready for you to publish yourself. "
                + "These folders are used once the Social Media step is built."), grid);
    }

    private void setOutput(Settings.Platform platform, String folder, TextField field) {
        Dialogs.attempt("The folder was not saved", () -> {
            settings().outputFolder(platform, folder);
            field.setText(settings().outputFolder(platform));
        });
    }

    private VBox backup() {
        Button make = button("Back up now", () -> backupTo(window.context().paths().backups()));
        Button other = button("Back up to another folder…", () -> {
            String folder = chooseFolder("Folder for the backup");
            if (folder != null) backupTo(Path.of(folder));
        });
        Button restore = button("Restore a backup…", () -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose a SuDasa backup");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SuDasa backup", "*.zip"));
            chooser.setInitialDirectory(window.context().paths().backups().toFile());
            File file = chooser.showOpenDialog(root.getScene().getWindow());
            if (file != null && Dialogs.confirm("Restore " + file.getName() + "?",
                    "This replaces everything in SuDasa. Your current data is backed up first.", "Restore")) {
                Dialogs.attempt("The backup was not restored", () -> {
                    if (!window.saveAll()) throw new java.io.IOException("An open document could not be saved, so nothing was changed.");
                    Path safety = window.context().restore(file.toPath());
                    window.reloadEverything();
                    Dialogs.info("Backup restored", "Your earlier data is kept in " + safety);
                });
            }
        });
        return new VBox(16, note("A backup is one zip file with your activities, documents, settings and instructions. "
                + "It is not encrypted. It does not include the files in your knowledge base folders."),
                new HBox(8, make, other), restore);
    }

    private void backupTo(Path folder) {
        if (!window.saveAll()) {
            Dialogs.info("No backup was made", "An open document could not be saved. Please fix that first.");
            return;
        }
        Task<Path> task = new Task<>() {
            @Override protected Path call() throws Exception { return window.context().backup(folder); }
        };
        root.setDisable(true);
        window.status("Backing up…");
        task.setOnSucceeded(e -> {
            root.setDisable(false);
            window.status("Backup saved: " + task.getValue());
        });
        task.setOnFailed(e -> {
            root.setDisable(false);
            window.status("Backup failed");
            Dialogs.error("No backup was made", task.getException());
        });
        Thread.ofPlatform().name("backup").start(task);
    }

    private VBox deleted() throws Exception {
        ListView<Node> list = new ListView<>();
        list.setPrefHeight(260);
        list.setPlaceholder(new Label("Nothing has been deleted"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Node n, boolean empty) {
                super.updateItem(n, empty);
                setText(empty || n == null ? null : n.title());
                setGraphic(empty || n == null ? null : Icons.of(n.kind()));
            }
        });
        list.getItems().setAll(window.context().workspace().deleted());
        // The page may already be open when something is deleted.
        root.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> reload(list));
        root.sceneProperty().addListener((o, a, b) -> { if (b != null) reload(list); });
        Button restore = button("Restore", () -> Dialogs.attempt("The item was not restored", () -> {
            Node node = list.getSelectionModel().getSelectedItem();
            window.context().workspace().restore(node);
            window.tree().refresh(node.id());
            reload(list);
        }));
        restore.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        list.setPrefHeight(200);
        ListView<PlanItem> plans = new ListView<>();
        plans.setPrefHeight(200);
        plans.setPlaceholder(new Label("No deleted plans"));
        plans.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(PlanItem i, boolean empty) {
                super.updateItem(i, empty);
                setText(empty || i == null ? null : i.type() + ": " + i.title());
            }
        });
        Runnable reloadPlans = () -> Dialogs.attempt("The deleted plans could not be loaded",
                () -> plans.getItems().setAll(window.context().plans().deleted()));
        reloadPlans.run();
        root.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> reloadPlans.run());
        root.sceneProperty().addListener((o, a, b) -> { if (b != null) reloadPlans.run(); });
        Button restorePlan = button("Restore", () -> Dialogs.attempt("The plan was not restored", () -> {
            window.context().plans().restore(plans.getSelectionModel().getSelectedItem());
            reloadPlans.run();
        }));
        restorePlan.disableProperty().bind(plans.getSelectionModel().selectedItemProperty().isNull());
        return new VBox(12, note("Deleted activities, documents and plans stay here until you restore them."),
                list, restore, new Label("Plans"), plans, restorePlan);
    }

    private VBox categories() throws Exception {
        ListView<PlanService.Category> list = new ListView<>();
        list.setPrefHeight(260);
        list.setPlaceholder(new Label("No categories"));
        Dialogs.Action reload = () -> list.getItems().setAll(window.context().plans().categories());
        reload.run();
        Button add = button("Add category…", () -> Dialogs.ask("Name of the new category", "").ifPresent(name ->
                Dialogs.attempt("The category was not added", () -> {
                    window.context().plans().addCategory(null, name);
                    reload.run();
                })));
        Button inside = button("Add sub-category…", () -> {
            var parent = list.getSelectionModel().getSelectedItem();
            Dialogs.ask("New sub-category in " + parent.path().split(" › ")[0], "").ifPresent(name ->
                    Dialogs.attempt("The sub-category was not added", () -> {
                        window.context().plans().addCategory(parent, name);
                        reload.run();
                    }));
        });
        Button rename = button("Rename…", () -> {
            var chosen = list.getSelectionModel().getSelectedItem();
            Dialogs.ask("Rename " + chosen.path(), chosen.name()).ifPresent(name ->
                    Dialogs.attempt("The category was not renamed", () -> {
                        window.context().plans().renameCategory(chosen, name);
                        reload.run();
                    }));
        });
        Button delete = button("Delete…", () -> {
            var chosen = list.getSelectionModel().getSelectedItem();
            if (Dialogs.confirm("Delete " + chosen.path() + "?", chosen.parentId() == null
                    ? "Its sub-categories go too. The plans in it are kept, without a category. This can't be undone."
                    : "The plans in it move to the category above. This can't be undone.", "Delete")) {
                Dialogs.attempt("The category was not deleted", () -> {
                    window.context().plans().deleteCategory(chosen);
                    reload.run();
                });
            }
        });
        for (Button b : new Button[] {inside, rename, delete}) b.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        return new VBox(12, note("Categories and sub-categories for your plans."), list, new HBox(8, add, inside, rename, delete));
    }

    private void reload(ListView<Node> list) {
        Dialogs.attempt("The deleted items could not be loaded",
                () -> list.getItems().setAll(window.context().workspace().deleted()));
    }
}
