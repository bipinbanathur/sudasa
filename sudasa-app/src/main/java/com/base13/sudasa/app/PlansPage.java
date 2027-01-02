package com.base13.sudasa.app;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Money;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanItem.Period;
import com.base13.sudasa.core.PlanItem.Status;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.PlanService.Category;
import com.base13.sudasa.core.PlanService.GroupBy;

/** One list of plans: a year, month, week or day, the goals or tasks of a project, the tasks without a project, or everything. The chosen item's details are on the right. */
final class PlansPage implements Page {

    static final String ALL = "plans.all";
    static final String TASKS = "plans.tasks";

    private enum Kind { PERIOD, EVERYTHING, GOALS, TASKS, LOOSE }

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");

    private enum Show {
        EVERYTHING("Everything"), OPEN("Open"), OVERDUE("Overdue"), SOON("Due in 7 days"), BLOCKED("Blocked"),
        NO_DATE("No end date"), DONE("Completed");
        private final String label;
        Show(String label) { this.label = label; }
        @Override public String toString() { return label; }

        boolean accepts(PlanItem i, LocalDate today) {
            return switch (this) {
                case EVERYTHING -> true;
                case OPEN -> i.status().open();
                case OVERDUE -> i.overdue(today);
                case SOON -> i.status().open() && i.due() != null && !i.due().isBefore(today) && !i.due().isAfter(today.plusDays(7));
                case BLOCKED -> i.status() == Status.BLOCKED;
                case NO_DATE -> i.status().open() && i.due() == null;
                case DONE -> i.status() == Status.COMPLETED;
            };
        }
    }

    private static final Category ANY = new Category(-1, null, "", "All categories");

    private final MainWindow window;
    /** Null for the view of everything. */
    private final Period period;
    private final Kind kind;
    /** The project whose goals or tasks are shown. */
    private final Long project;
    private LocalDate day = LocalDate.now();
    private final BorderPane root = new BorderPane();
    private final SplitPane split = new SplitPane();
    private final TreeTableView<PlanItem> table = new TreeTableView<>(new TreeItem<>());
    private final Label heading = new Label();
    private final Label summary = new Label();
    private final ComboBox<Category> category = new ComboBox<>();
    private final ComboBox<Show> show = new ComboBox<>();
    private final ComboBox<PlanItem.Type> type = new ComboBox<>();
    private final ComboBox<GroupBy> group = new ComboBox<>();
    private final TextField quick = new TextField();
    /** Lines that only hold others: headings, and goals or projects from another plan. */
    private final Set<Long> grouped = new HashSet<>();
    private final Set<Long> collapsed = new HashSet<>();
    private final PlanDetail detail;
    private PlanService.Snapshot all;
    private Map<Long, String> categoryNames = Map.of();
    private final Map<Long, String> contactNames = new HashMap<>();
    private String currency = "";
    private final javafx.scene.layout.FlowPane figures = new javafx.scene.layout.FlowPane(12, 12);
    private boolean refreshing;

    PlansPage(MainWindow window, String view) {
        this(window, ALL.equals(view) ? Kind.EVERYTHING : TASKS.equals(view) ? Kind.LOOSE : Kind.PERIOD,
                ALL.equals(view) || TASKS.equals(view) ? null : Period.valueOf(view.substring("plans.".length()).toUpperCase(java.util.Locale.ROOT)), null);
    }

    static PlansPage goals(MainWindow window, long project) { return new PlansPage(window, Kind.GOALS, null, project); }
    static PlansPage tasks(MainWindow window, long project) { return new PlansPage(window, Kind.TASKS, null, project); }

    private PlansPage(MainWindow window, Kind kind, Period period, Long project) {
        this.window = window;
        this.kind = kind;
        this.period = period;
        this.project = project;
        this.detail = new PlanDetail(window, this::refresh, () -> select(-1));
        heading.getStyleClass().add("title-3");
        summary.getStyleClass().add("text-muted");

        HBox top = new HBox(8);
        top.setAlignment(Pos.CENTER_LEFT);
        if (period != null) {
            top.getChildren().addAll(button("‹", () -> go(period.move(day, -1))), button(period == Period.DAY ? "Today" : "This " + period.toString().toLowerCase(java.util.Locale.ROOT), this::today),
                    button("›", () -> go(period.move(day, 1))));
        }
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        show.getItems().setAll(Show.values());
        show.setValue(Show.EVERYTHING);
        category.getItems().setAll(ANY);
        category.setValue(ANY);
        group.getItems().setAll(GroupBy.values());
        Dialogs.attempt("The view could not be read", () -> group.setValue(window.context().settings().planGroups()));
        group.valueProperty().addListener((o, a, b) -> {
            if (refreshing) return;
            Dialogs.attempt("The view was not remembered", () -> window.context().settings().planGroups(group.getValue()));
            refresh();
        });
        show.setOnAction(e -> refresh());
        category.setOnAction(e -> refresh());
        top.getChildren().addAll(heading, space);
        HBox views = kind == Kind.GOALS ? new HBox(8, new Label("View"), show) : kind == Kind.TASKS ? new HBox(8, new Label("View"), group, show) : new HBox(8, new Label("View"), group, category, show);
        views.setAlignment(Pos.CENTER_LEFT);

        quick.setPromptText(switch (period) {
            case null -> kind == Kind.GOALS ? "What do you want to reach?" : "What is it? It gets no date until you set one";
            case YEAR -> "What is it? It ends when the year ends";
            case MONTH -> "What is it? It ends when the month ends";
            case WEEK -> "What is it? It ends when the week ends";
            case DAY -> "What is it? It ends when the day ends";
        });
        type.getItems().setAll(switch (kind) {
            case GOALS -> List.of(PlanItem.Type.GOAL);
            case TASKS -> List.of(PlanItem.Type.TASK, PlanItem.Type.SUBTASK, PlanItem.Type.MILESTONE);
            case LOOSE -> List.of(PlanItem.Type.TASK, PlanItem.Type.SUBTASK, PlanItem.Type.MILESTONE, PlanItem.Type.GOAL);
            case PERIOD, EVERYTHING -> List.of(PlanItem.Type.values());
        });
        type.setValue(kind == Kind.GOALS ? PlanItem.Type.GOAL : period == null ? PlanItem.Type.TASK : period.usualType());
        quick.setOnAction(e -> add());
        HBox.setHgrow(quick, Priority.ALWAYS);
        HBox adding = new HBox(8, new Label("New"), type, quick, button("Add", this::add));
        adding.setAlignment(Pos.CENTER_LEFT);
        VBox header = project != null ? new VBox(10, adding, views, summary) : new VBox(10, top, figures, adding, views);
        header.setPadding(new Insets(14, 16, 10, 16));
        root.setTop(header);

        buildTable();
        split.getItems().setAll(table);
        root.setCenter(split);
        refresh();
    }

    BorderPane root() { return root; }
    TreeTableView<PlanItem> table() { return table; }
    PlanDetail detail() { return detail; }
    TextField quick() { return quick; }
    String summary() { return summary.getText(); }
    String title() { return kind == Kind.LOOSE ? "Tasks" : period == null ? "All plans" : period.plan() + " plan"; }

    /** Stores text still being typed. False when it was refused. */
    @Override public boolean save() { return detail.save(); }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setOnAction(e -> action.run());
        return b;
    }

    void today() { go(LocalDate.now()); }

    void go(LocalDate to) {
        if (!save()) return;
        day = to;
        refresh();
    }

    private String periodTitle() {
        return switch (period) {
            case null -> title();
            case YEAR -> String.valueOf(day.getYear());
            case MONTH -> day.format(DateTimeFormatter.ofPattern("MMMM yyyy"));
            case WEEK -> period.first(day).format(DateTimeFormatter.ofPattern("d MMM")) + " – " + DATE.format(period.last(day));
            case DAY -> day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"));
        };
    }

    private void add() {
        if (quick.getText().isBlank() || !save()) return;
        Dialogs.attempt("The item was not added", () -> {
            Long in = category.getValue() == ANY ? null : Long.valueOf(category.getValue().id());
            PlanItem item;
            if (type.getValue() == PlanItem.Type.SUBTASK) {
                PlanItem task = taskFor();
                if (task == null) return;
                item = window.context().plans().createInside(task, quick.getText());
            } else if (project != null) {
                item = window.context().plans().createInside(all.get(project), quick.getText(), type.getValue(), Period.DAY, null);
            } else {
                item = window.context().plans().create(quick.getText(), type.getValue(), period == null ? Period.DAY : period, period == null ? null : day, in);
            }
            if (item.type() == PlanItem.Type.PROJECT) window.tree().refresh();
            quick.clear();
            if (!show.getValue().accepts(item, LocalDate.now())) show.setValue(Show.EVERYTHING);
            refresh();
            select(item.id());
        });
    }

    private record Choice(PlanItem task) {
        @Override public String toString() { return task.title(); }
    }

    /** The task a new sub task belongs to: the chosen one, or one the user picks. Null when there is none. */
    private PlanItem taskFor() {
        PlanItem chosen = selected();
        if (chosen != null && chosen.type().holdsSubtasks()) return chosen;
        List<Choice> tasks = scope().stream().filter(i -> i.type() == PlanItem.Type.TASK && i.status().open()).map(Choice::new).toList();
        if (tasks.isEmpty()) {
            Dialogs.info("Add a task first", "A sub task always belongs to a task, and there is no open task here yet.");
            return null;
        }
        javafx.scene.control.ChoiceDialog<Choice> dialog = new javafx.scene.control.ChoiceDialog<>(tasks.getFirst(), tasks);
        dialog.setTitle("SuDasa");
        dialog.setHeaderText("Which task does it belong to?");
        dialog.setGraphic(null);
        return dialog.showAndWait().map(Choice::task).orElse(null);
    }

    /** Everything this list is about, before the filters. */
    private List<PlanItem> scope() {
        List<PlanItem> items = new ArrayList<>();
        switch (kind) {
            case EVERYTHING -> all.all().forEach(items::add);
            case PERIOD -> all.inPeriod(period, day, LocalDate.now()).forEach(id -> items.add(all.get(id)));
            case GOALS -> all.inProject(project).stream().filter(i -> i.type() == PlanItem.Type.GOAL).forEach(items::add);
            case TASKS -> all.inProject(project).stream().filter(i -> i.type() != PlanItem.Type.GOAL).forEach(items::add);
            case LOOSE -> items.addAll(all.withoutProject());
        }
        return items;
    }

    /** Shows one item, clearing filters that would hide it. */
    void reveal(long id) {
        show.setValue(Show.EVERYTHING);
        category.setValue(ANY);
        for (PlanItem i = all.get(id); i != null; i = i.parentId() == null ? null : all.get(i.parentId())) collapsed.remove(i.id());
        refresh();
        select(id);
    }

    @Override public void refresh() {
        if (refreshing) return;
        refreshing = true;
        try {
            Dialogs.attempt("The plans could not be loaded", this::load);
        } finally {
            refreshing = false;
        }
        PlanItem chosen = selected();
        showDetail(chosen);
    }

    private void load() throws Exception {
        PlanItem before = selected();
        LocalDate today = LocalDate.now();
        PlanService plans = window.context().plans();
        List<Category> categories = new ArrayList<>(plans.categories());
        categoryNames = new HashMap<>();
        categories.forEach(c -> categoryNames.put(c.id(), c.path()));
        Category wanted = category.getValue();
        categories.addFirst(ANY);
        category.getItems().setAll(categories);
        category.setValue(categories.stream().filter(c -> wanted != null && c.id() == wanted.id()).findFirst().orElse(ANY));
        Set<Long> accepted = new HashSet<>();
        for (Category c : categories) {
            if (c.id() == category.getValue().id() || c.parentId() != null && c.parentId() == category.getValue().id()) accepted.add(c.id());
        }

        all = plans.load();
        currency = window.context().settings().currency();
        contactNames.clear();
        if (project != null) {
            if (all.get(project) == null) return;
            plans.contacts(all.get(project)).forEach(c -> contactNames.put(c.id(), c.name()));
        }
        Set<Long> shown = new HashSet<>();
        scope().forEach(i -> shown.add(i.id()));
        shown.removeIf(id -> {
            PlanItem i = all.get(id);
            return !show.getValue().accepts(i, today) || category.getValue() != ANY && !accepted.contains(i.categoryId());
        });

        List<PlanItem> ordered = shown.stream().map(all::get).sorted(PlanService.ORDER).toList();
        Map<Long, TreeItem<PlanItem>> rows = new HashMap<>();
        TreeItem<PlanItem> top = new TreeItem<>();
        grouped.clear();
        for (PlanService.Row r : all.arrange(ordered, kind == Kind.GOALS ? GroupBy.NOTHING : group.getValue(), categories)) place(r, top, rows);
        table.setRoot(top);
        if (before != null && rows.containsKey(before.id())) table.getSelectionModel().select(rows.get(before.id()));

        heading.setText(periodTitle());
        List<PlanItem> counted = ordered.stream().filter(i -> i.status() != Status.CANCELLED).toList();
        long done = counted.stream().filter(i -> i.status() == Status.COMPLETED).count();
        long late = counted.stream().filter(i -> i.overdue(today)).count();
        long blocked = counted.stream().filter(i -> i.status() == Status.BLOCKED).count();
        double average = counted.stream().filter(i -> all.nearestParent(i, shown) == null)
                .mapToInt(all::progress).average().orElse(0);
        summary.setText(counted.isEmpty() ? "Nothing here yet" : done + " of " + counted.size() + " completed  ·  " + Math.round(average) + "% progress"
                + (late > 0 ? "  ·  " + late + " overdue" : "") + (blocked > 0 ? "  ·  " + blocked + " blocked" : ""));
        if (project == null) {
            long soon = counted.stream().filter(i -> i.status().open() && i.due() != null && !i.due().isBefore(today) && !i.due().isAfter(today.plusDays(7))).count();
            // What is inside another shown item already counts in that one.
            List<PlanItem> outer = counted.stream().filter(i -> all.nearestParent(i, shown) == null).toList();
            long estimated = outer.stream().map(i -> all.expense(i, false)).filter(java.util.Objects::nonNull).mapToLong(Long::longValue).sum();
            long actual = outer.stream().map(i -> all.expense(i, true)).filter(java.util.Objects::nonNull).mapToLong(Long::longValue).sum();
            figures.getChildren().setAll(DashboardPage.figure("Done", done + " of " + counted.size()), DashboardPage.figure("Progress", Math.round(average) + "%"), DashboardPage.figure("Overdue", String.valueOf(late)),
                    DashboardPage.figure("Due in 7 days", String.valueOf(soon)), DashboardPage.figure("Estimated expense", Money.format(estimated, currency)), DashboardPage.figure("Actual expense", Money.format(actual, currency)));
        }
    }

    private void place(PlanService.Row r, TreeItem<PlanItem> in, Map<Long, TreeItem<PlanItem>> rows) {
        PlanItem i = r.item() != null ? r.item() : heading(r.heading());
        TreeItem<PlanItem> row = new TreeItem<>(i);
        row.setExpanded(!collapsed.contains(i.id()));
        row.expandedProperty().addListener((o, was, is) -> { if (is) collapsed.remove(i.id()); else collapsed.add(i.id()); });
        rows.put(i.id(), row);
        if (r.item() == null || r.context()) grouped.add(i.id());
        in.getChildren().add(row);
        for (PlanService.Row inside : r.rows()) place(inside, row, rows);
    }

    /** A line that is only a heading. It has a number below -1, so it is never taken for an item. */
    private static PlanItem heading(String text) {
        return new PlanItem(-2 - Math.abs((long) text.hashCode()), null, PlanItem.Type.TASK, Period.DAY, text, "", null, null, null, PlanItem.Priority.MEDIUM,
                Status.NOT_STARTED, 0, false, PlanItem.Repeat.NONE, null, PlanItem.Details.NONE);
    }

    private static boolean real(PlanItem i) { return i != null && i.id() > 0; }

    PlanItem selected() {
        TreeItem<PlanItem> row = table.getSelectionModel().getSelectedItem();
        return row == null || !real(row.getValue()) ? null : row.getValue();
    }

    ComboBox<GroupBy> group() { return group; }
    ComboBox<PlanItem.Type> type() { return type; }

    void select(long id) {
        TreeItem<PlanItem> row = find(table.getRoot(), id);
        if (row == null) {
            table.getSelectionModel().clearSelection();
            return;
        }
        for (TreeItem<PlanItem> p = row.getParent(); p != null; p = p.getParent()) p.setExpanded(true);
        table.getSelectionModel().select(row);
        if (table.getRow(row) > 8) table.scrollTo(table.getRow(row) - 3);
    }

    private static TreeItem<PlanItem> find(TreeItem<PlanItem> from, long id) {
        if (from.getValue() != null && from.getValue().id() == id) return from;
        for (TreeItem<PlanItem> c : from.getChildren()) {
            TreeItem<PlanItem> found = find(c, id);
            if (found != null) return found;
        }
        return null;
    }

    private void showDetail(PlanItem item) {
        if (item == null) {
            split.getItems().setAll(table);
            detail.show(null, all);
            return;
        }
        detail.show(item, all);
        if (split.getItems().size() == 1) {
            split.getItems().add(detail.root());
            split.setDividerPositions(0.62);
        }
    }

    private void change(PlanItem item, PlanItem changed) {
        if (!save()) {
            refresh();
            return;
        }
        Dialogs.attempt("The change was not saved", () -> {
            var next = window.context().plans().update(changed);
            next.ifPresent(n -> window.status("Done. The next one is planned for " + DATE.format(n.due())));
        });
        detail.reload();
        refresh();
    }

    // Table

    private <T> TreeTableColumn<PlanItem, PlanItem> column(String title, double width) {
        TreeTableColumn<PlanItem, PlanItem> c = new TreeTableColumn<>(title);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue().getValue()));
        c.setPrefWidth(width);
        c.setMinWidth(width);
        c.setSortable(false);
        c.setReorderable(false);
        return c;
    }

    private TreeTableColumn<PlanItem, PlanItem> text(String title, double width, java.util.function.Function<PlanItem, String> value) {
        TreeTableColumn<PlanItem, PlanItem> c = column(title, width);
        c.setCellFactory(v -> new TreeTableCell<>() {
            @Override protected void updateItem(PlanItem i, boolean empty) {
                super.updateItem(i, empty);
                setText(empty || !real(i) ? null : value.apply(i));
            }
        });
        return c;
    }

    private void buildTable() {
        table.setShowRoot(false);
        table.setPlaceholder(new Label("Nothing planned here. Choose what to add above, name it and press Enter."));
        table.setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_FLEX_NEXT_COLUMN);
        TreeTableColumn<PlanItem, PlanItem> name = column("Item", 300);
        name.setMinWidth(160);
        name.setCellFactory(v -> new NameCell());
        TreeTableColumn<PlanItem, PlanItem> progress = column("Progress", 105);
        progress.setCellFactory(v -> new ProgressCell());
        TreeTableColumn<PlanItem, PlanItem> types = text("Type", 80, i -> i.type().toString());
        TreeTableColumn<PlanItem, PlanItem> categoryColumn = text("Category", 130,
                i -> i.categoryId() == null ? "" : categoryNames.getOrDefault(i.categoryId(), ""));
        TreeTableColumn<PlanItem, PlanItem> priority = text("Priority", 75, i -> i.priority().toString());
        TreeTableColumn<PlanItem, PlanItem> start = text("Start date", 105, i -> i.start() == null ? "" : DATE.format(i.start()));
        TreeTableColumn<PlanItem, PlanItem> goal = text("Goal", 115, i -> all.goal(i) == null || all.goal(i) == i ? "" : all.goal(i).title());
        TreeTableColumn<PlanItem, PlanItem> contact = text("Contact", 90, i -> i.details().contactId() == null ? "" : contactNames.getOrDefault(i.details().contactId(), ""));
        TreeTableColumn<PlanItem, PlanItem> estimated = text("Estimated", 85, i -> Money.format(all.expense(i, false), currency));
        TreeTableColumn<PlanItem, PlanItem> actual = text("Actual", 85, i -> Money.format(all.expense(i, true), currency));
        TreeTableColumn<PlanItem, PlanItem> statuses = text("Status", 95, i -> i.status().toString());
        TreeTableColumn<PlanItem, PlanItem> end = text(kind == Kind.GOALS ? "Target date" : "End date", 100, i -> i.due() == null ? "" : DATE.format(i.due()));
        List<TreeTableColumn<PlanItem, PlanItem>> wide = switch (kind) {
            case GOALS -> List.of(name, statuses, start, end, estimated, actual, progress);
            case TASKS -> List.of(name, types, goal, contact, statuses, end, estimated, actual, progress);
            default -> List.of(name, types, categoryColumn, statuses, priority, end, progress);
        };
        table.getColumns().setAll(wide);
        // The details beside the table show the rest, so the names get their room.
        List<TreeTableColumn<PlanItem, PlanItem>> narrow = List.of(name, statuses, end, progress);
        split.getItems().addListener((javafx.collections.ListChangeListener<javafx.scene.Node>) c -> {
            List<TreeTableColumn<PlanItem, PlanItem>> wanted = split.getItems().size() == 1 ? wide : narrow;
            if (!table.getColumns().equals(wanted)) table.getColumns().setAll(wanted);
        });
        table.setTreeColumn(name);
        table.setRowFactory(v -> new TreeTableRow<>() {
            @Override protected void updateItem(PlanItem i, boolean empty) {
                super.updateItem(i, empty);
                getStyleClass().removeAll("overdue", "closed", "group");
                setContextMenu(null);
                if (empty || i == null) return;
                if (grouped.contains(i.id())) getStyleClass().add("group");
                if (!real(i)) return;
                if (i.overdue(LocalDate.now())) getStyleClass().add("overdue");
                if (!i.status().open()) getStyleClass().add("closed");
                setContextMenu(menu(i));
            }
        });
        table.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (!refreshing) showDetail(selected());
        });
        table.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DELETE && selected() != null) detail.delete(selected());
        });
    }

    private ContextMenu menu(PlanItem item) {
        ContextMenu menu = new ContextMenu();
        LocalDate today = LocalDate.now();
        Period in = item.period();
        String name = in.toString().toLowerCase(java.util.Locale.ROOT);
        menu.getItems().addAll(entry("Add inside…", () -> detail.addInside(item, this::select)), new SeparatorMenuItem(),
                entry(in == Period.DAY ? "Plan for today" : "Plan for this " + name, () -> change(item, item.plannedFor(in, today))),
                entry(in == Period.DAY ? "Plan for tomorrow" : "Plan for next " + name, () -> change(item, item.plannedFor(in, in.move(today, 1)))), new SeparatorMenuItem(),
                item.type() == PlanItem.Type.PROJECT ? entry("Open the project", () -> window.openProject(item.id())) : entry("Move into…", () -> detail.move(item)), entry("Delete…", () -> detail.delete(item)));
        return menu;
    }

    private static MenuItem entry(String text, Runnable action) {
        MenuItem m = new MenuItem(text);
        m.setOnAction(e -> action.run());
        return m;
    }

    private final class NameCell extends TreeTableCell<PlanItem, PlanItem> {
        private final CheckBox done = new CheckBox();

        NameCell() {
            done.setFocusTraversable(false);
            done.setOnAction(e -> {
                PlanItem i = getItem();
                change(i, i.withStatus(done.isSelected() ? Status.COMPLETED : i.percent() > 0 ? Status.IN_PROGRESS : Status.NOT_STARTED));
            });
        }

        @Override protected void updateItem(PlanItem i, boolean empty) {
            super.updateItem(i, empty);
            setText(empty || i == null ? null : i.title());
            setGraphic(empty || !real(i) ? null : done);
            if (!empty && i != null) done.setSelected(i.status() == Status.COMPLETED);
        }
    }

    private final class ProgressCell extends TreeTableCell<PlanItem, PlanItem> {
        private final ProgressBar bar = new ProgressBar();
        private final Label figure = new Label();
        private final HBox box = new HBox(6, bar, figure);

        ProgressCell() {
            bar.setPrefWidth(55);
            box.setAlignment(Pos.CENTER_LEFT);
        }

        @Override protected void updateItem(PlanItem i, boolean empty) {
            super.updateItem(i, empty);
            setGraphic(empty || !real(i) ? null : box);
            if (empty || !real(i)) return;
            int percent = all.progress(i);
            bar.setProgress(percent / 100.0);
            figure.setText(percent + "%");
        }
    }
}
