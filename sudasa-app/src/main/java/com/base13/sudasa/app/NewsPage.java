package com.base13.sudasa.app;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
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

    /** What the list is limited to: nothing, everything followed, one topic or place, or one of the user's own tags. */
    private record Only(String label, boolean followed, long topic, String tag) {
        @Override public String toString() { return label; }
    }

    private static final Only EVERYTHING = new Only("Everything", false, -1, null);
    private static final Only FOLLOWED = new Only("Only what I follow", true, -1, null);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final MainWindow window;
    private final long nodeId;
    private final String view;
    private final BorderPane root = new BorderPane();
    private final Label title = new Label();
    private final TextField filter = new TextField();
    private final ComboBox<Age> age = new ComboBox<>();
    private final ComboBox<Only> only = new ComboBox<>();
    private final Label why = new Label();
    private final Label reading = new Label("Reading the whole report…");
    private final PauseTransition open = new PauseTransition(javafx.util.Duration.millis(600));
    private final ListView<Story> list = new ListView<>();
    private final Preview preview;
    private final FlowPane actions = new FlowPane(8, 8);
    private final TextField tags = new TextField();
    private final TextArea note = new TextArea();
    private final VBox own = new VBox(6, why, new Label("Your note and tags"), tags, note);
    private final Hyperlink start = new Hyperlink("Choose your news sources in Settings");
    private Node node;
    private Map<Long, List<NewsService.Match>> matches = Map.of();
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
        HBox top = new HBox(8, title, space, menu("Topics and places", item("Follow a topic…", () -> window.news().follow(false)),
                item("Follow a place…", () -> window.news().follow(true)), item("See and change them all", () -> window.openSettings().select("News"))), collect, button("Make today's brief", this::makeBrief));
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
        if (view.equals(NewsService.TOPIC)) choose.getChildren().add(button("Tags…", this::editWords));
        else choose.getChildren().add(only);
        only.getItems().setAll(EVERYTHING, FOLLOWED);
        only.setValue(EVERYTHING);
        only.valueProperty().addListener((o, a, b) -> { if (!filling && b != null) refresh(); });
        why.setWrapText(true);
        why.getStyleClass().addAll("text-small", "text-muted");
        reading.getStyleClass().addAll("text-small", "text-muted");
        reading.setVisible(false);
        open.setOnFinished(e -> readInFull(shown, false, s -> { }));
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
            matches = news().matches(wanted);
            Only chosen = only.getValue();
            if (!view.equals(NewsService.TOPIC)) {
                wanted = wanted.stream().filter(s -> !chosen.followed() || matches.containsKey(s.lead().storyId()))
                        .filter(s -> chosen.topic() < 0 || matches.getOrDefault(s.lead().storyId(), List.of()).stream().anyMatch(m -> m.topic().id() == chosen.topic()))
                        .filter(s -> chosen.tag() == null || List.of(s.lead().tags().split(", ")).contains(chosen.tag())).toList();
            }
            List<Only> choices = new ArrayList<>(List.of(EVERYTHING, FOLLOWED));
            for (Node t : news().topics()) choices.add(new Only((news().place(t) ? "Place: " : "Topic: ") + t.title(), false, t.id(), null));
            stories.stream().flatMap(s -> java.util.Arrays.stream(s.lead().tags().split(", "))).filter(t -> !t.isBlank()).distinct().sorted()
                    .forEach(t -> choices.add(new Only("My tag: " + t, false, -1, t)));
            List<Story> result = wanted;
            boolean none = news().sources().isEmpty();
            start.setVisible(none);
            start.setManaged(none);
            list.setPlaceholder(new Label(view.equals(NewsService.SAVED) ? "Nothing saved yet" : none ? "No sources yet" : "No reports here. Try a longer time."));
            filling = true;
            try {
                if (!choices.equals(only.getItems())) {
                    only.getItems().setAll(choices);
                    only.setValue(choices.contains(chosen) ? chosen : EVERYTHING);
                }
                list.getItems().setAll(result);
                showMatches();
                if (shown != null) {
                    long id = shown.lead().storyId();
                    result.stream().filter(s -> s.lead().storyId() == id).findFirst().ifPresent(s -> list.getSelectionModel().select(s));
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
        showMatches();
        open.stop();
        boolean whole = story.articles().stream().allMatch(a -> a.fullNote() != null && a.fullNote().isEmpty());
        boolean untried = story.articles().stream().anyMatch(a -> a.fullNote() == null);
        Dialogs.attempt("The settings could not be read", () -> { if (untried && window.context().settings().newsInFull()) open.playFromStart(); });
        own.setVisible(true);
        own.setManaged(true);
        Button keep = button(story.saved() ? "Remove from saved" : "Save", () -> {
            if (Dialogs.attempt("The story was not saved", () -> news().save(story, !story.saved()))) reload();
        });
        Button explain = button("Explain with AI…", () -> readInFull(story, false, s -> window.ai().ask("The reports on this story, related ones you collected",
                () -> news().explain(s, window.context().settings().aiChoice()), (text, by) -> explained(s, text, by))));
        explain.disableProperty().bind(window.ai().running());
        actions.getChildren().setAll(button("Open at the publisher", () -> window.openLink(story.lead().url())), keep, explain,
                menu("Use my own chat", item("Copy the reports for Claude or ChatGPT", () -> readInFull(story, false, s -> window.ai().copy(() -> news().explainInChat(s, window.context().settings().aiChoice())))),
                        item("Paste the answer", () -> window.ai().paste(() -> news().explainInChat(story, window.context().settings().aiChoice()), (text, by) -> explained(story, text, by)))),
                button("Make a post…", () -> window.makePost(story.lead().title(), NewsService.reports(List.of(story)), NewsService.sources(story))));
        if (!whole) actions.getChildren().add(1, button(untried ? "Read in full" : "Try again to read in full", () -> readInFull(story, true, s -> { })));
        actions.getChildren().add(reading);
    }

    private void showMatches() {
        why.setText(shown == null ? "" : about(shown));
        why.setVisible(!why.getText().isEmpty());
        why.setManaged(why.isVisible());
    }

    /** Such as "Kerala (Kochi), Law & Governance (Supreme Court)". */
    private String about(Story story) {
        List<NewsService.Match> found = matches.getOrDefault(story.lead().storyId(), List.of());
        return found.isEmpty() ? "" : "Matches " + found.stream().map(m -> m.topic().title() + (m.words().isEmpty() ? "" : " (" + String.join(", ", m.words()) + ")")).collect(java.util.stream.Collectors.joining(", "));
    }

    /** Reads the publishers' pages in the background, then goes on with what is known now. */
    private void readInFull(Story story, boolean again, java.util.function.Consumer<Story> then) {
        if (story == null) return;
        NewsService news = news();
        long id = story.lead().storyId();
        Task<Story> task = new Task<>() {
            @Override protected Story call() throws Exception {
                Story now = news.story(id).orElse(story);
                news.readInFull(now, again);
                return news.story(id).orElse(now);
            }
        };
        task.setOnSucceeded(e -> {
            reading.setVisible(false);
            if (shown != null && shown.lead().storyId() == id && !task.getValue().equals(shown)) show(task.getValue());
            then.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            reading.setVisible(false);
            if (!(task.getException() instanceof java.io.InterruptedIOException)) Dialogs.error("The report could not be read", task.getException());
        });
        reading.setVisible(true);
        window.start("news-read", task);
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
            var typed = Dialogs.ask("Tags for " + node.title() + ": words, places, people or institutions" + ", separated by commas", news().words(node));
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

    private final class Cell extends ListCell<Story> {
        private final Label headline = new Label();
        private final Label detail = new Label();
        private final Label topics = new Label();
        private final VBox box = new VBox(2, headline, detail, topics);

        Cell() {
            setPrefWidth(0);
            headline.setWrapText(true);
            headline.getStyleClass().add("text-bold");
            detail.getStyleClass().addAll("text-small", "text-muted");
            topics.getStyleClass().addAll("text-small", "accent");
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
            String tagged = matches.getOrDefault(story.lead().storyId(), List.of()).stream().map(m -> m.topic().title()).collect(java.util.stream.Collectors.joining(", "));
            topics.setText(tagged);
            topics.setVisible(!tagged.isEmpty());
            topics.setManaged(!tagged.isEmpty());
            setGraphic(box);
        }
    }
}
