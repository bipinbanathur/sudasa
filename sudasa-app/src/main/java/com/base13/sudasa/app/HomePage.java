package com.base13.sudasa.app;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.stream.StreamSupport;
import javafx.geometry.Insets;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanService;

/** The first page: today's date and the documents worked on last. */
final class HomePage {

    private final MainWindow window;
    private final VBox content = new VBox(8);
    private final ScrollPane root = new ScrollPane(content);

    HomePage(MainWindow window) {
        this.window = window;
        content.setPadding(new Insets(28, 36, 28, 36));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }

    private void addToday() throws Exception {
        LocalDate today = LocalDate.now();
        PlanService.Snapshot all = window.context().plans().load();
        List<PlanItem> open = StreamSupport.stream(all.all().spliterator(), false)
                .filter(i -> i.status().open()).sorted(PlanService.ORDER).toList();
        addPlans("Overdue", open.stream().filter(i -> i.overdue(today)).toList(), all);
        addPlans("Due today", open.stream().filter(i -> today.equals(i.due())).toList(), all);
        addPlans("In progress", open.stream().filter(i -> i.status() == PlanItem.Status.IN_PROGRESS
                && !i.overdue(today) && !today.equals(i.due())).toList(), all);
        Hyperlink plan = new Hyperlink("Open today's plan");
        plan.setOnAction(e -> window.openPlans("plans.day").today());
        content.getChildren().add(plan);
    }

    private void addNews() throws Exception {
        var stories = window.context().news().stories(null, java.time.Duration.ofDays(1)).stream()
                .sorted(java.util.Comparator.comparingInt((com.base13.sudasa.core.news.NewsService.Story s) -> s.publishers().size()).reversed()).limit(5).toList();
        if (stories.isEmpty()) return;
        Label heading = new Label("In the news");
        heading.getStyleClass().add("title-4");
        heading.setPadding(new Insets(16, 0, 0, 0));
        content.getChildren().add(heading);
        for (var s : stories) {
            Hyperlink link = new Hyperlink(s.lead().title());
            link.setOnAction(e -> window.openStory(s));
            Label detail = new Label(String.join(", ", s.publishers()));
            detail.getStyleClass().addAll("text-small", "text-muted");
            HBox row = new HBox(10, link, detail);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            content.getChildren().add(row);
        }
        var brief = window.context().news().briefToday();
        if (brief.isPresent()) {
            Hyperlink link = new Hyperlink("Open today's brief");
            link.setOnAction(e -> window.show(brief.get()));
            content.getChildren().add(link);
        }
    }

    private void addPlans(String title, List<PlanItem> items, PlanService.Snapshot all) {
        if (items.isEmpty()) return;
        Label heading = new Label(title + " (" + items.size() + ")");
        heading.getStyleClass().add("title-4");
        heading.setPadding(new Insets(16, 0, 0, 0));
        content.getChildren().add(heading);
        for (PlanItem item : items.subList(0, Math.min(8, items.size()))) {
            Hyperlink link = new Hyperlink(item.title());
            link.setOnAction(e -> window.openPlan(item));
            Label detail = new Label(item.type() + "  ·  " + all.progress(item) + "%"
                    + (item.due() == null ? "" : "  ·  due " + PlansPage.DATE.format(item.due())));
            detail.getStyleClass().addAll("text-small", "text-muted");
            HBox row = new HBox(10, link, detail);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            content.getChildren().add(row);
        }
        if (items.size() > 8) content.getChildren().add(new Label("and " + (items.size() - 8) + " more in Projects"));
    }

    void refresh() {
        Label date = new Label(LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)));
        date.getStyleClass().add("title-2");
        content.getChildren().setAll(date);
        Dialogs.attempt("Today's plans could not be loaded", this::addToday);
        Dialogs.attempt("The news could not be loaded", this::addNews);
        Label heading = new Label("Recent documents");
        heading.getStyleClass().add("title-4");
        heading.setPadding(new Insets(16, 0, 0, 0));
        content.getChildren().add(heading);
        Dialogs.attempt("The recent documents could not be loaded", () -> {
            DateTimeFormatter time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());
            var recent = window.context().workspace().recentDocuments(12);
            for (Node node : recent) {
                Hyperlink link = new Hyperlink(node.title());
                link.setOnAction(e -> window.show(node));
                Label detail = new Label(window.context().workspace().location(node) + "  ·  " + time.format(node.updatedAt()));
                detail.getStyleClass().addAll("text-small", "text-muted");
                HBox row = new HBox(10, link, detail);
                row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                content.getChildren().add(row);
            }
            if (recent.isEmpty()) {
                Label hint = new Label("Nothing yet. Right-click an activity on the left and choose New document, "
                        + "or choose New activity above to add your own.");
                hint.setWrapText(true);
                content.getChildren().add(hint);
            }
        });
    }
}
