package com.base13.sudasa.app;

import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.PlanService.Contact;

/** One project: general facts, goals, contacts, tasks and notes, each in a tab. */
final class ProjectPage implements Page {

    private final MainWindow window;
    private final long id;
    private final BorderPane root = new BorderPane();
    private final Label title = new Label();
    private final Label about = new Label();
    private final TabPane tabs = new TabPane();
    private final PlanDetail general;
    private final PlansPage goals;
    private final PlansPage tasks;
    private final NotesPane notes;
    private final TableView<Contact> contacts = new TableView<>();

    ProjectPage(MainWindow window, long id) {
        this.window = window;
        this.id = id;
        general = new PlanDetail(window, this::refreshHead, () -> { }, true);
        goals = PlansPage.goals(window, id);
        tasks = PlansPage.tasks(window, id);
        notes = new NotesPane(window, "Write project notes", new NotesPane.Source() {
            @Override public List<Node> notes() throws Exception {
                var all = plans().load();
                List<Node> found = new ArrayList<>();
                if (all.get(id) == null) return found;
                List<PlanItem> items = new ArrayList<>(List.of(all.get(id)));
                items.addAll(all.inProject(id));
                for (PlanItem i : items) if (i.notesNode() != null) window.context().workspace().find(i.notesNode()).ifPresent(found::add);
                return found;
            }
            @Override public Node add() throws Exception { return PlanDetail.notes(window, plans().find(id).orElseThrow()); }
        });
        title.getStyleClass().add("title-3");
        about.getStyleClass().add("text-muted");
        HBox top = new HBox(12, title, about);
        top.setAlignment(Pos.BASELINE_LEFT);
        top.setPadding(new Insets(14, 16, 8, 16));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().setAll(new Tab("General", general.root()), new Tab("Goals", goals.root()), new Tab("Contacts", contacts()), new Tab("Tasks", tasks.root()), new Tab("Notes", notes.root()));
        tabs.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> {
            save();
            refresh();
        });
        root.setTop(top);
        root.setCenter(tabs);
        refresh();
    }

    BorderPane root() { return root; }
    PlanDetail general() { return general; }
    PlansPage goals() { return goals; }
    PlansPage tasks() { return tasks; }
    NotesPane notes() { return notes; }

    void showNotes(Node note) {
        select("Notes");
        notes.show(note);
    }

    @Override public void style(boolean dark, int fontSize) { notes.style(dark, fontSize); }

    TableView<Contact> people() { return contacts; }

    void select(String tab) { tabs.getTabs().stream().filter(t -> t.getText().equals(tab)).findFirst().ifPresent(tabs.getSelectionModel()::select); }

    /** Shows a goal or task of this project in its tab. */
    void reveal(PlanItem item) {
        boolean goal = item.type() == PlanItem.Type.GOAL;
        select(goal ? "Goals" : "Tasks");
        (goal ? goals : tasks).reveal(item.id());
    }

    @Override public boolean save() { return general.save() & goals.save() & tasks.save() & notes.save(); }

    private PlanService plans() { return window.context().plans(); }

    private void refreshHead() {
        Dialogs.attempt("The project could not be loaded", () -> {
            var found = plans().find(id);
            if (found.isEmpty()) return;
            PlanItem p = found.get();
            title.setText(p.title());
            about.setText(String.join("  ·  ", List.of(p.details().code(), p.details().projectType(), p.status().toString()).stream().filter(s -> !s.isBlank()).toList()));
            window.tabTitle(this, p.title());
        });
    }

    @Override public void refresh() {
        refreshHead();
        Dialogs.attempt("The project could not be loaded", () -> {
            var all = plans().load();
            PlanItem p = all.get(id);
            if (p == null) return;
            general.show(p, all);
            contacts.getItems().setAll(plans().contacts(p));
        });
        goals.refresh();
        tasks.refresh();
        notes.refresh();
    }

    private static TableColumn<Contact, String> column(String name, double width, java.util.function.Function<Contact, String> value) {
        TableColumn<Contact, String> c = new TableColumn<>(name);
        c.setCellValueFactory(f -> new ReadOnlyStringWrapper(value.apply(f.getValue())));
        c.setPrefWidth(width);
        return c;
    }

    private VBox contacts() {
        contacts.setPlaceholder(new Label("No contacts yet"));
        contacts.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        contacts.getColumns().setAll(List.of(column("Name", 180, Contact::name), column("Type", 110, Contact::type), column("Phone", 130, Contact::phone),
                column("Mail", 200, Contact::mail), column("Note", 200, Contact::note)));
        contacts.setOnMouseClicked(e -> {
            Contact c = contacts.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && c != null) edit(c);
        });
        Button change = button("Change…", () -> edit(contacts.getSelectionModel().getSelectedItem()));
        Button mail = button("Write a mail", () -> window.openLink("mailto:" + contacts.getSelectionModel().getSelectedItem().mail()));
        Button remove = button("Remove…", () -> {
            Contact c = contacts.getSelectionModel().getSelectedItem();
            if (!Dialogs.confirm("Remove " + c.name() + "?", "Tasks with this contact stay, without one. This can't be undone.", "Remove")) return;
            Dialogs.attempt("The contact was not removed", () -> {
                plans().delete(c);
                refresh();
            });
        });
        var none = contacts.getSelectionModel().selectedItemProperty().isNull();
        change.disableProperty().bind(none);
        remove.disableProperty().bind(none);
        mail.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() -> contacts.getSelectionModel().getSelectedItem() == null
                || contacts.getSelectionModel().getSelectedItem().mail().isEmpty(), contacts.getSelectionModel().selectedItemProperty()));
        VBox box = new VBox(10, new HBox(8, button("Add a contact…", () -> edit(new Contact(0, id, "", "", "", "", ""))), change, mail, remove), contacts);
        VBox.setVgrow(contacts, javafx.scene.layout.Priority.ALWAYS);
        box.setPadding(new Insets(14, 16, 16, 16));
        return box;
    }

    private void edit(Contact c) {
        Dialogs.attempt("The contact was not saved", () -> {
            TextField name = new TextField(c.name());
            name.setPrefColumnCount(28);
            ComboBox<String> type = new ComboBox<>();
            List<String> types = new ArrayList<>(plans().options(PlanService.Option.CONTACT));
            if (!c.type().isEmpty() && !types.contains(c.type())) types.add(c.type());
            types.addFirst("");
            type.getItems().setAll(types);
            type.setValue(c.type());
            type.setMaxWidth(Double.MAX_VALUE);
            TextField phone = new TextField(c.phone());
            TextField mail = new TextField(c.mail());
            TextField note = new TextField(c.note());
            GridPane grid = new GridPane(12, 8);
            grid.addRow(0, new Label("Name"), name);
            grid.addRow(1, new Label("Type"), type);
            grid.addRow(2, new Label("Phone"), phone);
            grid.addRow(3, new Label("Mail"), mail);
            grid.addRow(4, new Label("Note"), note);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText(c.id() == 0 ? "New contact" : "Change the contact");
            dialog.getDialogPane().setContent(grid);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
            javafx.application.Platform.runLater(name::requestFocus);
            if (dialog.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
            plans().save(new Contact(c.id(), id, name.getText(), type.getValue(), phone.getText(), mail.getText(), note.getText()));
            refresh();
        });
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }
}
