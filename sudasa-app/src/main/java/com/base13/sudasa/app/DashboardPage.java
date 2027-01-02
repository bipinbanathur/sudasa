package com.base13.sudasa.app;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Money;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.PlanService.Category;
import com.base13.sudasa.core.PlanService.Report;

/** How all projects stand, or those of one category. */
final class DashboardPage implements Page {

    /** The category for projects that have none. */
    static final long NO_CATEGORY = 0;

    private static final String PROJECTS = "projects";

    private enum Show {
        OPEN("Open projects"), ALL("All projects"), DONE("Completed projects");
        private final String label;
        Show(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    private final MainWindow window;
    /** Null for all. */
    private final Long category;
    private final VBox content = new VBox(14);
    private final ScrollPane overview = new ScrollPane(content);
    private final BorderPane root = new BorderPane(overview);
    /** What the dashboard shows: the projects, or what is planned for a day, a week and so on. */
    private final Map<String, ToggleButton> choices = new LinkedHashMap<>();
    private final Map<String, PlansPage> plans = new HashMap<>();
    private String chosen = PROJECTS;
    private final Label title = new Label();
    private final ComboBox<Show> show = new ComboBox<>();
    private final FlowPane figures = new FlowPane(12, 12);
    private final TableView<Report> table = new TableView<>();
    private final VBox attention = new VBox(4);
    private String currency = "";
    private List<Category> categories = List.of();

    DashboardPage(MainWindow window, Long category) {
        this.window = window;
        this.category = category;
        title.getStyleClass().add("title-3");
        show.getItems().setAll(Show.values());
        show.setValue(Show.OPEN);
        show.setOnAction(e -> refresh());
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        Button add = new Button("New project…");
        add.getStyleClass().add("accent");
        add.setOnAction(e -> newProject(window, category));
        HBox top = new HBox(8, title, space, show, add);
        top.setAlignment(Pos.CENTER_LEFT);
        buildTable();
        content.setPadding(new Insets(16, 20, 24, 20));
        content.getChildren().setAll(top, figures, table, attention);
        overview.setFitToWidth(true);
        if (category == null) root.setTop(chooser());
        refresh();
    }

    BorderPane root() { return root; }

    private HBox chooser() {
        ToggleGroup one = new ToggleGroup();
        HBox row = new HBox();
        String[][] all = {{PROJECTS, "Projects"}, {"plans.day", "Daily"}, {"plans.week", "Weekly"}, {"plans.month", "Monthly"}, {"plans.year", "Yearly"}, {PlansPage.ALL, "Everything"}};
        for (int i = 0; i < all.length; i++) {
            String view = all[i][0];
            ToggleButton b = new ToggleButton(all[i][1]);
            b.setToggleGroup(one);
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.getStyleClass().add(i == 0 ? "left-pill" : i == all.length - 1 ? "right-pill" : "center-pill");
            b.setOnAction(e -> choose(view));
            choices.put(view, b);
            row.getChildren().add(b);
        }
        choices.get(PROJECTS).setSelected(true);
        row.setPadding(new Insets(14, 20, 2, 20));
        return row;
    }

    private void choose(String view) {
        if (!save()) {
            choices.get(chosen).setSelected(true);
            return;
        }
        chosen = view;
        choices.get(view).setSelected(true);
        root.setCenter(view.equals(PROJECTS) ? overview : plans.computeIfAbsent(view, v -> new PlansPage(window, v)).root());
        refresh();
    }

    /** Shows what is planned for a day, week, month or year, or everything. */
    PlansPage plans(String view) {
        choose(view);
        return plans.get(view);
    }

    DashboardPage projects() {
        if (category == null && !chosen.equals(PROJECTS)) choose(PROJECTS);
        return this;
    }

    @Override public boolean save() { return chosen.equals(PROJECTS) || plans.get(chosen).save(); }

    TableView<Report> table() { return table; }

    private <T> TableColumn<Report, T> column(String name, double width, Function<Report, T> value) {
        TableColumn<Report, T> c = new TableColumn<>(name);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(value.apply(f.getValue())));
        c.setPrefWidth(width);
        return c;
    }

    private TableColumn<Report, Long> money(String name, Function<Report, Long> value) {
        TableColumn<Report, Long> c = column(name, 90, value);
        c.setCellFactory(v -> new TableCell<>() {
            @Override protected void updateItem(Long amount, boolean empty) {
                super.updateItem(amount, empty);
                setText(empty || amount == null ? null : Money.format(amount, currency));
                setAlignment(Pos.CENTER_RIGHT);
            }
        });
        return c;
    }

    private TableColumn<Report, LocalDate> date(String name, Function<Report, LocalDate> value) {
        TableColumn<Report, LocalDate> c = column(name, 100, value);
        c.setCellFactory(v -> new TableCell<>() {
            @Override protected void updateItem(LocalDate d, boolean empty) {
                super.updateItem(d, empty);
                setText(empty || d == null ? null : PlansPage.DATE.format(d));
            }
        });
        return c;
    }

    private void buildTable() {
        table.setPlaceholder(new Label("No projects here yet. Choose New project to add one."));
        table.setMinHeight(260);
        table.setPrefHeight(340);
        TableColumn<Report, Integer> progress = column("Progress", 100, Report::progress);
        progress.setCellFactory(v -> new TableCell<>() {
            private final ProgressBar bar = new ProgressBar();
            private final Label figure = new Label();
            private final HBox box = new HBox(6, bar, figure);
            {
                bar.setPrefWidth(55);
                box.setAlignment(Pos.CENTER_LEFT);
            }
            @Override protected void updateItem(Integer p, boolean empty) {
                super.updateItem(p, empty);
                setGraphic(empty || p == null ? null : box);
                if (empty || p == null) return;
                bar.setProgress(p / 100.0);
                figure.setText(p + "%");
            }
        });
        table.getColumns().setAll(List.of(column("Code", 60, r -> r.project().details().code()), column("Project", 150, r -> r.project().title()),
                column("Category", 95, r -> categoryName(r.project())), column("Type", 85, r -> r.project().details().projectType()),
                column("Status", 95, r -> r.project().status().toString()), progress, column("Tasks", 70, r -> r.done() + " of " + r.tasks()),
                column("Overdue", 75, Report::overdue), money("Estimated", Report::estimated), money("Actual", Report::actual),
                date("Target", r -> r.project().due()), date("Start", r -> r.project().start()),
                money("Left", r -> r.estimated() == null ? null : Long.valueOf(r.estimated() - (r.actual() == null ? 0 : r.actual())))));
        table.setRowFactory(v -> {
            TableRow<Report> row = new TableRow<>();
            row.setOnMouseClicked(e -> { if (!row.isEmpty() && e.getClickCount() == 2) window.openProject(row.getItem().project().id()); });
            return row;
        });
        table.setOnKeyPressed(e -> {
            Report r = table.getSelectionModel().getSelectedItem();
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && r != null) window.openProject(r.project().id());
        });
    }

    private String categoryName(PlanItem i) {
        return categories.stream().filter(c -> i.categoryId() != null && c.id() == i.categoryId()).map(Category::path).findFirst().orElse("");
    }

    @Override public void refresh() {
        if (!chosen.equals(PROJECTS)) {
            plans.get(chosen).refresh();
            return;
        }
        Dialogs.attempt("The projects could not be loaded", () -> {
            PlanService plans = window.context().plans();
            LocalDate today = LocalDate.now();
            currency = window.context().settings().currency();
            categories = plans.categories();
            title.setText(category == null ? "Dashboard" : categories.stream().filter(c -> c.id() == category).map(Category::path).findFirst().orElse("Without a category"));
            Set<Long> accepted = categories.stream().filter(c -> category != null && (c.id() == category || category.equals(c.parentId()))).map(Category::id).collect(Collectors.toSet());
            PlanService.Snapshot all = plans.load();
            List<Report> reports = all.projects().stream()
                    .filter(p -> category == null || (category == NO_CATEGORY ? p.categoryId() == null : p.categoryId() != null && accepted.contains(p.categoryId())))
                    .filter(p -> switch (show.getValue()) { case ALL -> true; case OPEN -> p.status().open(); case DONE -> p.status() == PlanItem.Status.COMPLETED; })
                    .map(p -> all.report(p, today)).toList();
            Report chosen = table.getSelectionModel().getSelectedItem();
            table.getItems().setAll(reports);
            table.sort();
            if (chosen != null) reports.stream().filter(r -> r.project().id() == chosen.project().id()).findFirst().ifPresent(table.getSelectionModel()::select);

            long tasks = reports.stream().mapToLong(Report::tasks).sum();
            long done = reports.stream().mapToLong(Report::done).sum();
            long late = reports.stream().mapToLong(Report::overdue).sum();
            // A project inside another one already counts in that one.
            List<Report> outer = reports.stream().filter(r -> !inside(r.project(), all, reports)).toList();
            long estimated = outer.stream().filter(r -> r.estimated() != null).mapToLong(Report::estimated).sum();
            long actual = outer.stream().filter(r -> r.actual() != null).mapToLong(Report::actual).sum();
            figures.getChildren().setAll(figure("Projects", String.valueOf(reports.size())), figure("Tasks done", done + " of " + tasks), figure("Overdue", String.valueOf(late)),
                    figure("Estimated expense", Money.format(estimated, currency)), figure("Actual expense", Money.format(actual, currency)),
                    figure(actual > estimated ? "Over the estimate" : "Left of the estimate", Money.format(Math.abs(estimated - actual), currency)));
            fillAttention(all, reports, today);
        });
    }

    private static boolean inside(PlanItem project, PlanService.Snapshot all, List<Report> reports) {
        return all.nearestParent(project, reports.stream().map(r -> r.project().id()).collect(Collectors.toSet())) != null;
    }

    static VBox figure(String name, String value) {
        Label figure = new Label(value);
        figure.getStyleClass().add("title-3");
        Label label = new Label(name);
        label.getStyleClass().addAll("text-small", "text-muted");
        VBox box = new VBox(2, figure, label);
        box.getStyleClass().add("figure");
        box.setMinWidth(130);
        return box;
    }

    private void fillAttention(PlanService.Snapshot all, List<Report> reports, LocalDate today) {
        attention.getChildren().clear();
        List<PlanItem> open = new ArrayList<>();
        for (Report r : reports) all.inProject(r.project().id()).stream().filter(i -> i.status().open() && i.due() != null && !i.due().isAfter(today.plusDays(7))).forEach(open::add);
        if (open.isEmpty()) return;
        open.sort(PlanService.ORDER);
        Label heading = new Label("Overdue, or due in the next 7 days");
        heading.getStyleClass().add("title-4");
        attention.getChildren().add(heading);
        for (PlanItem i : open.subList(0, Math.min(12, open.size()))) {
            Hyperlink link = new Hyperlink(i.title());
            link.setOnAction(e -> window.openPlan(i));
            Label detail = new Label(all.project(i).title() + "  ·  " + i.type() + "  ·  " + PlansPage.DATE.format(i.due()) + (i.overdue(today) ? "  ·  overdue" : ""));
            detail.getStyleClass().addAll("text-small", "text-muted");
            HBox row = new HBox(10, link, detail);
            row.setAlignment(Pos.CENTER_LEFT);
            attention.getChildren().add(row);
        }
        if (open.size() > 12) attention.getChildren().add(new Label("and " + (open.size() - 12) + " more"));
    }

    /** Asks for what is known at the start, adds the project and opens it. */
    static void newProject(MainWindow window, Long category) {
        Dialogs.attempt("The project was not added", () -> {
            PlanService plans = window.context().plans();
            Category none = new Category(-1, null, "", "No category");
            TextField name = new TextField();
            name.setPrefColumnCount(30);
            TextField code = new TextField();
            ComboBox<String> type = new ComboBox<>();
            type.getItems().setAll(plans.options(PlanService.Option.PROJECT));
            ComboBox<Category> in = new ComboBox<>();
            in.getItems().add(none);
            in.getItems().addAll(plans.categories());
            in.setValue(in.getItems().stream().filter(c -> category != null && c.id() == category).findFirst().orElse(none));
            DatePicker start = new DatePicker(LocalDate.now());
            DatePicker target = new DatePicker();
            TextField estimated = new TextField();
            estimated.setPromptText("Such as " + Money.format(1250000L, window.context().settings().currency()));
            Label problem = new Label();
            problem.getStyleClass().add("warning");
            problem.setWrapText(true);
            problem.setMaxWidth(420);
            GridPane grid = new GridPane(12, 8);
            grid.addRow(0, new Label("Project name"), name);
            grid.addRow(1, new Label("Code"), code);
            grid.addRow(2, new Label("Type"), type);
            grid.addRow(3, new Label("Category"), in);
            grid.addRow(4, new Label("Start date"), start);
            grid.addRow(5, new Label("Target date"), target);
            grid.addRow(6, new Label("Estimated expense"), estimated);
            grid.add(problem, 0, 7, 2, 1);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("New project");
            dialog.getDialogPane().setContent(grid);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
            PlanItem[] made = new PlanItem[1];
            // What was typed stays when something is not right.
            dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
                try {
                    made[0] = plans.createProject(name.getText(), code.getText(), type.getValue() == null ? "" : type.getValue(), in.getValue() == none ? null : Long.valueOf(in.getValue().id()),
                            start.getValue(), target.getValue(), Money.parse(estimated.getText()));
                } catch (IllegalArgumentException | java.sql.SQLException x) {
                    problem.setText(x.getMessage());
                    dialog.getDialogPane().getScene().getWindow().sizeToScene();
                    e.consume();
                }
            });
            javafx.application.Platform.runLater(name::requestFocus);
            dialog.showAndWait();
            if (made[0] == null) return;
            window.tree().refresh();
            window.openProject(made[0].id());
        });
    }
}
