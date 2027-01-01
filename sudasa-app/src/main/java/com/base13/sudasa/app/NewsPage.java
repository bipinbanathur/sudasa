package com.base13.sudasa.app;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.news.NewsService.Story;

/** Collected news: everything, one topic, or what was saved. */
final class NewsPage implements Page {

    private enum Age {
        DAY("Last 24 hours", 1), DAYS("Last 3 days", 3), WEEK("Last 7 days", 7), MONTH("Last 30 days", 30);
        private final String label;
        private final Duration length;
        Age(String label, int days) { this.label = label; this.length = Duration.ofDays(days); }
        @Override public String toString() { return label; }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final MainWindow window;
    private final long nodeId;
    private final String view;
    private final BorderPane root = new BorderPane();
    private final Label title = new Label();
    private final TextField filter = new TextField();
    private final ComboBox<Age> age = new ComboBox<>();
    private final ListView<Story> list = new ListView<>();
    private final Preview preview;
    private final FlowPane actions = new FlowPane(8, 8);
    private final TextField tags = new TextField();
    private final TextArea note = new TextArea();
    private final VBox own = new VBox(6, new Label("Your note and tags"), tags, note);
    private final Hyperlink start = new Hyperlink("Choose your news sources in Settings");
    private Node node;
    private Story shown;
    private boolean filling;

    NewsPage(MainWindow window, Node node) {
        this.window = window;
        this.node = node;
        this.nodeId = node.id();
        this.view = node.view();
        preview = new Preview(window.context().paths().documents(), window::openLink);

        title.getStyleClass().add("title-3");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        Button collect = button("Collect news now", () -> window.news().collect());
        collect.getStyleClass().add("accent");
        collect.disableProperty().bind(window.news().running());
        HBox top = new HBox(8, title, space, collect, button("Make today's brief", this::makeBrief));
        top.setAlignment(Pos.CENTER_LEFT);
        filter.setPromptText("Show only reports with…");
        filter.setPrefColumnCount(20);
        PauseTransition wait = new PauseTransition(javafx.util.Duration.millis(250));
        wait.setOnFinished(e -> refresh());
        filter.textProperty().addListener((o, a, b) -> wait.playFromStart());
        age.getItems().setAll(Age.values());
        age.setValue(Age.DAYS);
        age.valueProperty().addListener((o, a, b) -> refresh());
        FlowPane choose = new FlowPane(8, 8, filter);
        choose.setAlignment(Pos.CENTER_LEFT);
        if (!view.equals(NewsService.SAVED)) choose.getChildren().add(age);
        if (view.equals(NewsService.TOPIC)) choose.getChildren().add(button("What belongs here…", this::editWords));
        Label status = new Label();
        status.setWrapText(true);
        status.getStyleClass().addAll("text-small", "text-muted");
        status.textProperty().bind(window.news().status());
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        start.setOnAction(e -> window.openSettings().select("News"));
        VBox head = new VBox(10, top, choose, status, start);
        head.setPadding(new Insets(16, 20, 12, 20));

        list.setCellFactory(v -> new Cell());
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> { if (!filling && b != null) show(b); });
        tags.setPromptText("Tags, separated by commas");
        note.setPromptText("Your note");
        note.setWrapText(true);
        note.setPrefRowCount(2);
        for (var field : List.of(tags, note)) field.focusedProperty().addListener((o, was, is) -> { if (!is) save(); });
        own.setPadding(new Insets(8, 20, 12, 20));
        actions.setPadding(new Insets(12, 20, 8, 20));
        BorderPane right = new BorderPane(preview.view());
        right.setTop(actions);
        right.setBottom(own);
        SplitPane split = new SplitPane(list, right);
        split.setDividerPositions(0.42);
        root.setTop(head);
        root.setCenter(split);
        showNothing();
    }

    BorderPane root() { return root; }
    ListView<Story> list() { return list; }
    TextField tags() { return tags; }
    TextArea note() { return note; }
    Preview preview() { return preview; }
    Node node() { return node; }

    private NewsService news() { return window.context().news(); }

    @Override public void style(boolean dark, int fontSize) { preview.style(dark, fontSize); }

    @Override public boolean save() {
        if (shown == null || filling) return true;
        if (note.getText().strip().equals(shown.lead().note()) && tags.getText().strip().equals(shown.lead().tags())) return true;
        return Dialogs.attempt("Your note was not saved", () -> {
            news().annotate(shown, note.getText(), tags.getText());
            shown = news().story(shown.lead().storyId()).orElse(shown);
            window.status("Saved");
        });
    }

    @Override public void refresh() {
        Dialogs.attempt("The news could not be loaded", () -> {
            var now = window.context().workspace().find(nodeId);
            if (now.isEmpty()) return;
            node = now.get();
            title.setText(view.equals(NewsService.ALL) ? "All news" : node.title());
            List<Story> stories = view.equals(NewsService.SAVED) ? news().saved()
                    : news().stories(view.equals(NewsService.TOPIC) ? node : null, age.getValue().length);
            String[] words = filter.getText().toLowerCase(Locale.ROOT).strip().split("\\s+");
            List<Story> wanted = stories.stream().filter(s -> {
                String all = s.articles().stream().map(a -> a.title() + " " + a.summary() + " " + a.publisher() + " " + a.tags() + " " + a.note())
                        .reduce("", (x, y) -> x + " " + y).toLowerCase(Locale.ROOT);
                return java.util.Arrays.stream(words).allMatch(all::contains);
            }).toList();
            boolean none = news().sources().isEmpty();
            start.setVisible(none);
            start.setManaged(none);
            list.setPlaceholder(new Label(view.equals(NewsService.SAVED) ? "Nothing saved yet" : none ? "No sources yet" : "No reports here. Try a longer time."));
            filling = true;
            try {
                list.getItems().setAll(wanted);
                if (shown != null) {
                    long id = shown.lead().storyId();
                    wanted.stream().filter(s -> s.lead().storyId() == id).findFirst().ifPresent(s -> list.getSelectionModel().select(s));
                }
            } finally {
                filling = false;
            }
        });
    }

    void show(Story story) {
        save();
        filling = true;
        shown = story;
        preview.update(NewsService.asMarkdown(story));
        tags.setText(story.lead().tags());
        note.setText(story.lead().note());
        filling = false;
        own.setVisible(true);
        own.setManaged(true);
        Button keep = button(story.saved() ? "Remove from saved" : "Save", () -> {
            if (Dialogs.attempt("The story was not saved", () -> news().save(story, !story.saved()))) reload();
        });
        Button explain = button("Explain…", () -> window.ai().ask("The reports on this story",
                () -> news().explain(story, window.context().settings().aiChoice()), (text, by) -> explained(story, text, by)));
        explain.disableProperty().bind(window.ai().running());
        actions.getChildren().setAll(button("Open at the publisher", () -> window.openLink(story.lead().url())), keep, explain,
                menu("Use my own chat", item("Copy the reports for Claude or ChatGPT", () -> window.ai().copy(() -> news().explain(story, window.context().settings().aiChoice()))),
                        item("Paste the answer", () -> window.ai().paste(() -> news().explain(story, window.context().settings().aiChoice()), (text, by) -> explained(story, text, by)))),
                button("Make a post…", () -> window.makePost(story.lead().title(), NewsService.reports(List.of(story)), NewsService.sources(story))));
    }

    private void explained(Story story, String text, String by) {
        if (Dialogs.attempt("The explanation was not kept", () -> news().explained(story, text, by)) && shown != null
                && shown.lead().storyId() == story.lead().storyId()) reload();
    }

    private void reload() {
        save();
        Dialogs.attempt("The story could not be loaded", () -> news().story(shown.lead().storyId()).ifPresent(this::show));
        refresh();
    }

    private void showNothing() {
        own.setVisible(false);
        own.setManaged(false);
        preview.update("*Choose a story on the left.*");
    }

    private void editWords() {
        Dialogs.attempt("The words were not saved", () -> {
            var typed = Dialogs.ask("Words, places, people or institutions that put a report in " + node.title() + ", separated by commas", news().words(node));
            if (typed.isEmpty()) return;
            news().words(node, typed.get());
            refresh();
        });
    }

    private void makeBrief() {
        Dialogs.attempt("The brief was not made", () -> {
            if (news().stories(null, Duration.ofDays(1)).isEmpty()) {
                throw new IllegalArgumentException("There are no reports from the last 24 hours. Collect news first.");
            }
            Node brief = news().saveBrief(news().brief(LocalDate.now(), window.context().settings().storiesPerTopic()));
            window.show(brief);
            window.status("The brief is saved in Daily Briefings");
        });
    }

    private static MenuButton menu(String text, MenuItem... items) {
        MenuButton menu = new MenuButton(text, null, items);
        menu.setMinWidth(Region.USE_PREF_SIZE);
        return menu;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static final class Cell extends ListCell<Story> {
        private final Label headline = new Label();
        private final Label detail = new Label();
        private final VBox box = new VBox(2, headline, detail);

        Cell() {
            setPrefWidth(0);
            headline.setWrapText(true);
            headline.getStyleClass().add("text-bold");
            detail.getStyleClass().addAll("text-small", "text-muted");
        }

        @Override protected void updateItem(Story story, boolean empty) {
            super.updateItem(story, empty);
            if (empty || story == null) {
                setGraphic(null);
                return;
            }
            headline.setText(story.lead().title());
            List<String> publishers = story.publishers();
            detail.setText((story.saved() ? "Saved  ·  " : "") + (publishers.size() == 1 ? publishers.getFirst() : publishers.getFirst() + " and " + (publishers.size() - 1) + " more")
                    + "  ·  " + TIME.format(story.latest()) + (story.lead().tags().isBlank() ? "" : "  ·  " + story.lead().tags()));
            setGraphic(box);
        }
    }
}
