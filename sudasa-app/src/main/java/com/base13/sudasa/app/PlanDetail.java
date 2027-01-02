package com.base13.sudasa.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.LongConsumer;
import java.util.function.UnaryOperator;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import com.base13.sudasa.core.Money;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.PlanService.Category;

/** Everything about one plan item. Each change is saved when it is made; there is no Save button. */
final class PlanDetail {

    /** The folder in the Projects activity that holds the notes. */
    static final String NOTES = "Plan notes";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault());
    private static final Category NONE = new Category(-1, null, "", "No category");

    private final MainWindow window;
    private final Runnable changed;
    private final Runnable close;
    /** True on a project's own page, which has other tabs for what is inside. */
    private final boolean general;
    private final VBox content = new VBox(12);
    private final ScrollPane root = new ScrollPane(content);

    private PlanItem item;
    private PlanService.Snapshot all;
    private boolean filling;
    private TextField title;
    private TextArea description;
    private TextArea comment;
    private Slider percent;
    private CheckBox fromChildren;
    private Label progressNote;
    private ComboBox<PlanItem.Status> status;
    private final VBox comments = new VBox(8);
    private final VBox history = new VBox(4);
    private final Label inside = new Label();

    PlanDetail(MainWindow window, Runnable changed, Runnable close) { this(window, changed, close, false); }

    PlanDetail(MainWindow window, Runnable changed, Runnable close, boolean general) {
        this.window = window;
        this.general = general;
        this.changed = changed;
        this.close = close;
        content.setPadding(new Insets(14, 16, 24, 16));
        root.setFitToWidth(true);
        root.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        root.setMinWidth(300);
        if (general) content.setMaxWidth(820);
    }

    ScrollPane root() { return root; }
    PlanItem item() { return item; }
    TextArea description() { return description; }
    TextArea comment() { return comment; }
    ComboBox<PlanItem.Status> status() { return status; }

    /** Shows an item. Showing the same item again only updates the calculated parts, so typing isn't interrupted. */
    void show(PlanItem next, PlanService.Snapshot snapshot) {
        all = snapshot;
        if (next != null && item != null && next.id() == item.id()) {
            item = next;
            updateCalculated();
            return;
        }
        save();
        item = next;
        if (next != null) build();
    }

    /** Fills the form again from what is stored. */
    void reload() {
        if (item == null) return;
        Dialogs.attempt("The item could not be loaded", () -> {
            Optional<PlanItem> stored = plans().find(item.id());
            if (stored.isEmpty()) return;
            item = stored.get();
            all = plans().load();
            build();
        });
    }

    /** Stores text still being typed. */
    boolean save() {
        if (item == null || title == null || filling) return true;
        if (title.getText().equals(item.title()) && description.getText().equals(item.description())) return true;
        return change(i -> i.withTitle(title.getText()).withDescription(description.getText()));
    }

    private PlanService plans() { return window.context().plans(); }

    private boolean change(UnaryOperator<PlanItem> edit) {
        if (filling) return true;
        boolean ok = Dialogs.attempt("The change was not saved", () -> {
            PlanItem wanted = edit.apply(item);
            if (wanted.equals(item)) return;
            var next = plans().update(wanted);
            item = plans().find(item.id()).orElseThrow();
            window.status(next.map(n -> "Done. The next one is planned for " + PlansPage.DATE.format(n.due())).orElse("Saved"));
        });
        if (ok) {
            changed.run();
            if (item.type() == PlanItem.Type.PROJECT) window.tree().refresh();
        } else {
            reload();
        }
        return ok;
    }

    private void build() {
        filling = true;
        try {
            Dialogs.attempt("The item could not be shown", this::fill);
        } finally {
            filling = false;
        }
    }

    private void fill() throws Exception {
        title = new TextField(item.title());
        title.getStyleClass().add("title-4");
        title.setOnAction(e -> save());
        title.focusedProperty().addListener((o, was, is) -> { if (!is) save(); });
        HBox.setHgrow(title, Priority.ALWAYS);
        HBox top = new HBox(8, title);
        if (!general) top.getChildren().add(button("Close", close));
        top.setAlignment(Pos.CENTER_LEFT);

        status = combo(List.of(PlanItem.Status.values()), item.status(), v -> change(i -> i.withStatus(v)));
        List<Category> categories = new ArrayList<>(List.of(NONE));
        categories.addAll(plans().categories());
        Category current = categories.stream().filter(c -> item.categoryId() != null && c.id() == item.categoryId()).findFirst().orElse(NONE);
        GridPane grid = new GridPane(12, 8);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().setAll(labels, fields);
        int row = 0;
        boolean project = item.type() == PlanItem.Type.PROJECT;
        PlanItem in = all.get(item.id()) == null ? null : all.project(all.get(item.id()));
        if (project) {
            TextField code = new TextField(item.details().code());
            code.setPromptText("A short code of your own");
            whenLeft(code, () -> item.details().code(), v -> i -> i.withDetails(i.details().withCode(v)));
            grid.addRow(row++, new Label("Code"), code);
            List<String> types = new ArrayList<>(plans().options(PlanService.Option.PROJECT));
            if (!item.details().projectType().isEmpty() && !types.contains(item.details().projectType())) types.add(item.details().projectType());
            types.addFirst("");
            grid.addRow(row++, new Label("Type"), combo(types, item.details().projectType(), v -> change(i -> i.withDetails(i.details().withProjectType(v))), v -> v.isEmpty() ? "No type" : v));
        }
        grid.addRow(row++, new Label("Status"), status);
        grid.addRow(row++, new Label("Priority"), combo(List.of(PlanItem.Priority.values()), item.priority(), v -> change(i -> i.withPriority(v))));
        grid.addRow(row++, new Label("Start date"), date(item.start(), v -> change(i -> i.type() == PlanItem.Type.GOAL || i.type() == PlanItem.Type.PROJECT ? i.withDates(v, i.due()) : i.startingOn(v))));
        grid.addRow(row++, new Label(project || item.type() == PlanItem.Type.GOAL ? "Target date" : "End date"), date(item.due(), v -> change(i -> i.withDates(i.start(), v))));
        grid.addRow(row++, new Label("Estimated expense"), money(false));
        grid.addRow(row++, new Label("Actual expense"), money(true));
        inside.setWrapText(true);
        inside.getStyleClass().setAll("label", "text-small", "text-muted");
        grid.add(inside, 1, row++);
        if (in != null && !project && item.type() != PlanItem.Type.GOAL) {
            List<Link> goals = new ArrayList<>(List.of(new Link(null, "No goal")));
            all.inProject(in.id()).stream().filter(g -> g.type() == PlanItem.Type.GOAL).forEach(g -> goals.add(new Link(g.id(), g.title())));
            grid.addRow(row++, new Label("Goal"), combo(goals, Link.of(goals, item.details().goalId()), v -> change(i -> i.withDetails(i.details().withGoal(v.id())))));
            List<Link> people = new ArrayList<>(List.of(new Link(null, "No contact")));
            plans().contacts(in).forEach(c -> people.add(new Link(c.id(), c.toString())));
            grid.addRow(row++, new Label("Contact"), combo(people, Link.of(people, item.details().contactId()), v -> change(i -> i.withDetails(i.details().withContact(v.id())))));
        }
        grid.addRow(row++, new Label("Repeat"), combo(List.of(PlanItem.Repeat.values()), item.repeat(), v -> change(i -> i.withRepeat(v))));
        grid.addRow(row++, new Label("Category"), combo(categories, current, v -> change(i -> i.withCategory(v == NONE ? null : Long.valueOf(v.id())))));
        if (!general) grid.addRow(row++, new Label(project ? "Kind" : "Type"), combo(List.of(PlanItem.Type.values()), item.type(), v -> change(i -> i.withType(v))));
        if (!general && (in == null || project || item.type() != PlanItem.Type.GOAL)) grid.addRow(row, new Label("Plan"), combo(PlanItem.Period.listed(), item.period(),
                v -> change(i -> i.plannedFor(v, i.start() != null ? i.start() : i.due() != null ? i.due() : LocalDate.now())), PlanItem.Period::plan));

        percent = new Slider(0, 100, item.percent());
        percent.setBlockIncrement(5);
        percent.setMajorTickUnit(25);
        percent.setShowTickMarks(true);
        percent.valueProperty().addListener((o, a, b) -> {
            if (percent.isValueChanging()) progressNote.setText(Math.round(b.doubleValue()) + "%");
            else if (!filling) commitPercent();
        });
        percent.valueChangingProperty().addListener((o, was, is) -> { if (!is) commitPercent(); });
        fromChildren = new CheckBox("Work it out from the items inside");
        fromChildren.setSelected(item.fromChildren());
        fromChildren.setOnAction(e -> change(i -> i.withFromChildren(fromChildren.isSelected())));
        progressNote = new Label();
        progressNote.setWrapText(true);

        description = new TextArea(item.description());
        description.setWrapText(true);
        description.setPrefRowCount(4);
        description.setPromptText("Details");
        description.focusedProperty().addListener((o, was, is) -> { if (!is) save(); });

        FlowPane actions = new FlowPane(8, 8);
        if (project && !general) actions.getChildren().add(button("Open the project", () -> window.openProject(item.id())));
        if (!general) actions.getChildren().add(button(item.type().holdsSubtasks() ? "Add sub task…" : "Add inside…", () -> addInside(item, id -> { })));
        actions.getChildren().add(button("Notes", this::openNotes));
        if (!general) actions.getChildren().add(button("Move into…", () -> move(item)));
        actions.getChildren().add(button("Delete…", () -> delete(item)));

        comment = new TextArea();
        comment.setWrapText(true);
        comment.setPrefRowCount(2);
        comment.setPromptText("Write a comment");
        Button add = button("Add comment", () -> Dialogs.attempt("The comment was not added", () -> {
            plans().addComment(item, comment.getText());
            comment.clear();
            updateCalculated();
        }));
        TitledPane past = new TitledPane("History", history);
        past.setExpanded(false);
        past.setAnimated(false);
        content.getChildren().setAll(top, actions, grid, section("Progress"), progressNote, percent, fromChildren,
                section("Description"), description, section("Comments"), comment, add, comments, past);
        root.setVvalue(0);
        updateCalculated();
    }

    private record Link(Long id, String label) {
        @Override public String toString() { return label; }
        static Link of(List<Link> all, Long id) { return all.stream().filter(l -> java.util.Objects.equals(l.id(), id)).findFirst().orElse(all.getFirst()); }
    }

    /** Stores what was typed when the user leaves the field or presses Enter. */
    private void whenLeft(TextField field, java.util.function.Supplier<String> stored, java.util.function.Function<String, UnaryOperator<PlanItem>> edit) {
        Runnable commit = () -> { if (!filling && !field.getText().strip().equals(stored.get())) change(i -> edit.apply(field.getText()).apply(i)); };
        field.setOnAction(e -> commit.run());
        field.focusedProperty().addListener((o, was, is) -> { if (!is) commit.run(); });
    }

    private TextField money(boolean actual) throws Exception {
        String sign = window.context().settings().currency();
        java.util.function.Supplier<String> stored = () -> Money.format(actual ? item.details().actual() : item.details().estimated(), sign);
        TextField field = new TextField(stored.get());
        field.setPromptText("Such as " + Money.format(1250000L, sign));
        whenLeft(field, stored, v -> i -> i.withDetails(actual ? i.details().withActual(Money.parse(v)) : i.details().withEstimated(Money.parse(v))));
        return field;
    }

    private static Label section(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("text-bold");
        return label;
    }

    private void commitPercent() { change(i -> i.withPercent((int) Math.round(percent.getValue()))); }

    private void updateCalculated() {
        boolean before = filling;
        filling = true;
        Dialogs.attempt("The comments and history could not be loaded", () -> {
            boolean calculated = all.calculated(item);
            boolean completed = item.status() == PlanItem.Status.COMPLETED;
            PlanItem now = all.get(item.id()) == null ? item : all.get(item.id());
            String sign = window.context().settings().currency();
            Long estimated = all.expenseInside(now, false);
            Long actual = all.expenseInside(now, true);
            inside.setText(estimated == null && actual == null ? "" : "What is inside adds up to " + (estimated == null ? "no estimate" : Money.format(estimated, sign) + " estimated")
                    + (actual == null ? "" : " and " + Money.format(actual, sign) + " spent") + ". An amount above is used instead of it.");
            inside.setVisible(!inside.getText().isEmpty());
            inside.setManaged(inside.isVisible());
            long parts = all.parts(item.id()).stream().filter(c -> c.status() != PlanItem.Status.CANCELLED).count();
            progressNote.setText(all.progress(item) + "%" + (completed ? ", because it is completed"
                    : calculated ? ", the average of the " + (parts == 1 ? "item" : parts + " items") + " inside" : ", set by you"));
            percent.setDisable(completed || calculated);
            if (!percent.isValueChanging()) percent.setValue(completed || calculated ? all.progress(item) : item.percent());
            fromChildren.setVisible(parts > 0);
            fromChildren.setManaged(parts > 0);
            comments.getChildren().clear();
            for (PlanService.Entry c : plans().comments(item)) {
                Label text = new Label(c.text());
                text.setWrapText(true);
                Label when = new Label(TIME.format(c.at()));
                when.getStyleClass().addAll("text-small", "text-muted");
                Region space = new Region();
                HBox.setHgrow(space, Priority.ALWAYS);
                Button remove = button("Delete", () -> {
                    if (Dialogs.confirm("Delete this comment?", "This can't be undone.", "Delete")) {
                        Dialogs.attempt("The comment was not deleted", () -> {
                            plans().deleteComment(c);
                            updateCalculated();
                        });
                    }
                });
                remove.getStyleClass().addAll("flat", "small");
                HBox line = new HBox(8, when, space, remove);
                line.setAlignment(Pos.CENTER_LEFT);
                comments.getChildren().add(new VBox(2, line, text));
            }
            history.getChildren().clear();
            for (PlanService.Entry e : plans().history(item)) {
                Label line = new Label(TIME.format(e.at()) + "   " + e.text());
                line.setWrapText(true);
                line.getStyleClass().add("text-small");
                history.getChildren().add(line);
            }
        });
        filling = before;
    }

    void addInside(PlanItem parent, LongConsumer then) {
        if (!save()) return;
        TextField name = new TextField();
        name.setPrefColumnCount(28);
        ComboBox<PlanItem.Type> type = new ComboBox<>();
        type.getItems().setAll(parent.type().holdsSubtasks() ? List.of(PlanItem.Type.SUBTASK)
                : java.util.Arrays.stream(PlanItem.Type.values()).filter(t -> t != PlanItem.Type.SUBTASK).toList());
        type.setValue(parent.type().child());
        ComboBox<PlanItem.Period> plan = new ComboBox<>();
        plan.setConverter(new StringConverter<>() {
            @Override public String toString(PlanItem.Period p) { return p == null ? "" : p.plan(); }
            @Override public PlanItem.Period fromString(String s) { return null; }
        });
        plan.getItems().setAll(PlanItem.Period.listed());
        plan.setValue(parent.period());
        LocalDate today = LocalDate.now();
        boolean later = parent.start() != null && parent.start().isAfter(today) || parent.due() != null && parent.due().isBefore(today);
        DatePicker day = new DatePicker(later ? parent.start() != null ? parent.start() : parent.due() : today);
        Label ends = new Label();
        Runnable tell = () -> ends.setText(day.getValue() == null ? "Without dates" : PlansPage.DATE.format(plan.getValue().first(day.getValue()))
                + " to " + PlansPage.DATE.format(plan.getValue().last(day.getValue())));
        plan.valueProperty().addListener((o, a, b) -> tell.run());
        day.valueProperty().addListener((o, a, b) -> tell.run());
        tell.run();
        GridPane grid = new GridPane(12, 8);
        grid.addRow(0, new Label("Name"), name);
        grid.addRow(1, new Label("Type"), type);
        grid.addRow(2, new Label("Plan"), plan);
        grid.addRow(3, new Label("For"), day);
        grid.add(ends, 1, 4);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("SuDasa");
        dialog.setHeaderText("New item inside " + parent.title());
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        javafx.application.Platform.runLater(name::requestFocus);
        if (dialog.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
        Dialogs.attempt("The item was not added", () -> {
            PlanItem added = plans().createInside(parent, name.getText(), type.getValue(), plan.getValue(), day.getValue());
            changed.run();
            then.accept(added.id());
            window.status("Added to the " + plan.getValue().plan().toLowerCase(java.util.Locale.ROOT) + " plan");
        });
    }

    void delete(PlanItem target) {
        if (!save()) return;
        if (!Dialogs.confirm("Delete " + target.title() + "?",
                "Everything inside it goes too. You can bring it back from Settings, under Deleted items.", "Delete")) return;
        Dialogs.attempt("The item was not deleted", () -> {
            plans().delete(target);
            changed.run();
            if (target.type() == PlanItem.Type.PROJECT) window.projectDeleted(target.id());
        });
    }

    private record Place(PlanItem item, String label) {
        @Override public String toString() { return label; }
    }

    void move(PlanItem target) {
        if (!save()) return;
        Dialogs.attempt("The item was not moved", () -> {
            PlanService.Snapshot now = plans().load();
            List<Place> places = new ArrayList<>();
            for (PlanItem i : now.all()) {
                if (i.id() == target.id() || !i.status().open() || target.type() == PlanItem.Type.SUBTASK && !i.type().holdsSubtasks()) continue;
                StringBuilder path = new StringBuilder(i.title());
                for (PlanItem p = i; p.parentId() != null && now.get(p.parentId()) != null; ) {
                    p = now.get(p.parentId());
                    path.insert(0, p.title() + " › ");
                }
                places.add(new Place(i, path.toString()));
            }
            places.sort((a, b) -> a.label().compareToIgnoreCase(b.label()));
            Place topLevel = new Place(null, "(Top level, not inside anything)");
            if (target.type() != PlanItem.Type.SUBTASK) places.addFirst(topLevel);
            Place current = places.stream().filter(p -> p.item() != null && target.parentId() != null && p.item().id() == target.parentId())
                    .findFirst().orElse(topLevel);
            ChoiceDialog<Place> dialog = new ChoiceDialog<>(current, places);
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("Move " + target.title() + " into");
            dialog.setGraphic(null);
            Optional<Place> chosen = dialog.showAndWait();
            if (chosen.isPresent() && chosen.get() != current) {
                plans().move(target, chosen.get().item());
                changed.run();
            }
        });
    }

    /** Opens the item's Markdown document, making it the first time. */
    void openNotes() {
        if (!save()) return;
        Dialogs.attempt("The notes could not be opened", () -> {
            Node document = notes(window, item);
            item = plans().find(item.id()).orElseThrow();
            window.show(document);
        });
    }

    /** The notes of an item. The tree doesn't list them; they are reached from the item and its project. */
    static Node notes(MainWindow window, PlanItem item) throws Exception {
        var workspace = window.context().workspace();
        Optional<Node> existing = item.notesNode() == null ? Optional.empty() : workspace.find(item.notesNode());
        if (existing.isPresent()) return existing.get();
        List<Node> nodes = workspace.all();
        Node activity = nodes.stream().filter(n -> PlansPage.ALL.equals(n.view())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The Projects activity was deleted. Restore it from Settings, under Deleted items."));
        Optional<Node> folder = nodes.stream().filter(n -> !n.isDocument() && n.title().equals(NOTES) && n.parentId() != null && n.parentId() == activity.id()).findFirst();
        Node document = workspace.createDocument(folder.isPresent() ? folder.get() : workspace.createFolder(activity, NOTES), item.title());
        window.context().plans().setNotes(item, document);
        return document;
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    private <T> ComboBox<T> combo(List<T> values, T current, java.util.function.Consumer<T> picked) {
        return combo(values, current, picked, Object::toString);
    }

    private <T> ComboBox<T> combo(List<T> values, T current, java.util.function.Consumer<T> picked, java.util.function.Function<T, String> label) {
        ComboBox<T> box = new ComboBox<>();
        box.setConverter(new StringConverter<>() {
            @Override public String toString(T v) { return v == null ? "" : label.apply(v); }
            @Override public T fromString(String s) { return null; }
        });
        box.getItems().setAll(values);
        box.setValue(current);
        box.setMaxWidth(Double.MAX_VALUE);
        box.valueProperty().addListener((o, a, b) -> { if (!filling && b != null) picked.accept(b); });
        return box;
    }

    private DatePicker date(LocalDate current, java.util.function.Consumer<LocalDate> picked) {
        DatePicker picker = new DatePicker(current);
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setPromptText("No date");
        picker.setConverter(new StringConverter<>() {
            @Override public String toString(LocalDate d) { return d == null ? "" : PlansPage.DATE.format(d); }
            @Override public LocalDate fromString(String s) {
                if (s == null || s.isBlank()) return null;
                for (String pattern : new String[] {"d MMM yyyy", "d/M/yyyy", "d-M-yyyy", "yyyy-M-d"}) {
                    try {
                        return LocalDate.parse(s.strip(), DateTimeFormatter.ofPattern(pattern));
                    } catch (DateTimeParseException e) {
                        // Try the next way of writing a date.
                    }
                }
                window.status("That date was not understood. Write it like 13 Jan 2027 or 13/1/2027.");
                return picker.getValue();
            }
        });
        // Text typed into a date box counts when the user leaves it, not only after Enter.
        picker.getEditor().focusedProperty().addListener((o, was, is) -> {
            if (!is) {
                picker.setValue(picker.getConverter().fromString(picker.getEditor().getText()));
                picker.getEditor().setText(picker.getConverter().toString(picker.getValue()));
            }
        });
        picker.valueProperty().addListener((o, a, b) -> { if (!filling) picked.accept(b); });
        return picker;
    }
}
