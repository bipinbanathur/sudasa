package com.base13.sudasa.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.concurrent.Task;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings.NewsTiming;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.news.NewsService.Site;
import com.base13.sudasa.core.news.NewsService.Source;

/** The News page in Settings: where news comes from, when, and what belongs to each category. */
final class NewsSettings {

    private record TopicChoice(Node topic) {
        @Override public String toString() { return topic == null ? "No fixed category, sort by tags" : topic.title(); }
    }

    private final MainWindow window;
    private final ListView<Source> list = new ListView<>();
    private final Label status = note("");
    private ChangeListener<Boolean> collected;
    private final TableView<Site> sites = new TableView<>();
    private final GridPane topics = new GridPane(12, 8);

    NewsSettings(MainWindow window) { this.window = window; }

    private NewsService news() { return window.context().news(); }

    VBox content() throws Exception {
        list.setPrefHeight(220);
        list.setPlaceholder(new Label("No sources yet"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Source s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty || s == null ? null : s.title() + (s.enabled() ? "" : "  ·  turned off")
                        + (s.topicId() == null ? "" : "  ·  " + topicName(s.topicId())) + (s.problem() == null ? "" : "  ·  " + s.problem()));
            }
        });
        reload();
        collected = (o, a, is) -> { if (!is) Dialogs.attempt("The sources could not be loaded", this::reload); };
        window.news().running().addListener(new WeakChangeListener<>(collected));
        Button suggested = button("Suggested sources…", this::suggest);
        Button add = button("Add an address…", this::addAddress);
        Button topic = button("Category…", () -> change(s -> chooseTopic("Category for " + s.title(), s.topicId())
                .map(t -> new Source(s.id(), s.title(), s.url(), t.topic() == null ? null : Long.valueOf(t.topic().id()), s.enabled(), null, null))));
        Button rename = button("Rename…", () -> change(s -> Dialogs.ask("Name of this source", s.title())
                .map(t -> new Source(s.id(), t, s.url(), s.topicId(), s.enabled(), null, null))));
        Button toggle = button("Turn on or off", () -> change(s -> Optional.of(new Source(s.id(), s.title(), s.url(), s.topicId(), !s.enabled(), null, null))));
        Button remove = button("Remove", () -> {
            Source s = list.getSelectionModel().getSelectedItem();
            if (Dialogs.confirm("Remove " + s.title() + "?", "Reports already collected from it stay.", "Remove")) {
                Dialogs.attempt("The source was not removed", () -> {
                    news().removeSource(s);
                    reload();
                });
            }
        });
        for (Button b : List.of(topic, rename, toggle, remove)) b.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());

        ChoiceBox<NewsTiming> timing = new ChoiceBox<>();
        timing.getItems().setAll(NewsTiming.values());
        timing.setValue(window.context().settings().newsTiming());
        timing.valueProperty().addListener((o, a, b) -> Dialogs.attempt("The setting was not saved", () -> window.context().settings().newsTiming(b)));
        Spinner<Integer> count = new Spinner<>(1, 20, window.context().settings().storiesPerTopic());
        count.valueProperty().addListener((o, a, b) -> Dialogs.attempt("The setting was not saved", () -> window.context().settings().storiesPerTopic(b)));
        CheckBox auto = new CheckBox("Make the daily brief when the first news of the day arrives");
        auto.setSelected(window.context().settings().newsAutoBrief());
        auto.setOnAction(e -> Dialogs.attempt("The setting was not saved", () -> window.context().settings().newsAutoBrief(auto.isSelected())));
        GridPane when = new GridPane(16, 12);
        when.addRow(0, new Label("Collect news"), timing);
        when.addRow(1, new Label("Stories for each topic in the brief"), count);

        CheckBox full = new CheckBox("Read the whole report on the publisher's page when I open a story");
        full.setSelected(window.context().settings().newsInFull());
        full.setOnAction(e -> Dialogs.attempt("The setting was not saved", () -> window.context().settings().newsInFull(full.isSelected())));
        fillTopics();
        return new VBox(12, heading("Categories"),
                note("Each category is listed under News in the tree, with its websites inside. The tags are for collected news only: SuDasa puts a story in a category "
                        + "when it finds one of these words, names or towns in it. Separate them with commas."),
                new FlowPane(8, 8, button("Add category…", () -> window.news().follow(false))), topics,
                heading("Websites"), note("Click a website in the tree to open it in SuDasa's own browser on the right. That browser hides adverts, banners and messages that cover the page, blocks video, sound and pop-up windows, and forgets cookies when SuDasa closes. If a page looks incomplete, click Adverts hidden above it to see everything."),
                websites(),
                heading("News collected for you"), note("This is for the daily brief and the list of stories, and separate from the websites above. SuDasa reads the public news feeds of the publishers you choose, directly from them. Like any website you visit, they can see your internet address, but nothing you keep here. Opening a story also opens its page at the publisher, unless you turn that off below. No AI is used for this."),
                list, new FlowPane(8, 8, suggested, add, topic, rename, toggle, remove), status, when, auto, full);
    }

    /** Shows topics and sources added elsewhere, unless the user is writing tags at this moment. */
    void refresh() {
        if (topics.getChildren().stream().anyMatch(n -> n instanceof TextField && n.isFocused())) return;
        Dialogs.attempt("The categories could not be loaded", () -> {
            fillTopics();
            fillSites();
            reload();
        });
    }

    private void fillTopics() throws Exception {
        topics.getChildren().clear();
        int row = 0;
        for (Node t : news().topics()) {
            TextField words = new TextField(news().words(t));
            GridPane.setHgrow(words, Priority.ALWAYS);
            words.focusedProperty().addListener((o, was, is) -> {
                if (!is) Dialogs.attempt("The words were not saved", () -> {
                    if (words.getText().equals(news().words(t))) return;
                    news().words(t, words.getText());
                    words.setText(news().words(t));
                });
            });
            Label name = new Label(t.title());
            name.setMinWidth(Region.USE_PREF_SIZE);
            ChoiceBox<String> kind = new ChoiceBox<>();
            kind.getItems().setAll("Topic", "Place");
            kind.setValue(news().place(t) ? "Place" : "Topic");
            kind.valueProperty().addListener((o, a, b) -> Dialogs.attempt("It was not changed", () -> news().place(t, b.equals("Place"))));
            boolean searched = news().sources().stream().anyMatch(s -> s.url().startsWith("https://www.bing.com/") && s.topicId() != null && s.topicId() == t.id());
            Button bing = button(searched ? "On Bing News" : "Add Bing News…", () -> {
                if (Dialogs.confirm("Look for " + t.title() + " on Bing News?", "You get reports from many publishers. Microsoft's Bing News gets the tags of this category each time news is collected.", "Add")) window.news().search(t);
            });
            bing.setDisable(searched);
            Button rename = button("Rename…", () -> Dialogs.ask("Rename " + t.title(), t.title()).ifPresent(n -> changeCategory(() -> window.context().workspace().rename(t, n))));
            Button remove = button("Remove…", () -> {
                if (Dialogs.confirm("Remove " + t.title() + "?", "It leaves the tree with its websites. You can bring it back from Deleted items.", "Remove")) changeCategory(() -> window.context().workspace().delete(t));
            });
            topics.addRow(row++, name, kind, words, bing, rename, remove);
        }
    }

    private void changeCategory(Dialogs.Action change) {
        Dialogs.attempt("The category was not changed", () -> {
            change.run();
            window.tree().refresh();
            fillTopics();
            fillSites();
            reload();
        });
    }

    private void fillSites() throws Exception {
        List<Long> known = news().topics().stream().map(Node::id).toList();
        sites.getItems().setAll(news().sites().stream().filter(s -> known.contains(s.topicId())).sorted(java.util.Comparator.comparingInt(s -> known.indexOf(s.topicId()))).toList());
    }

    private VBox websites() throws Exception {
        sites.setPrefHeight(240);
        sites.setPlaceholder(new Label("No websites yet"));
        sites.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        sites.getColumns().setAll(List.of(LibrarySettings.column("Category", 160, s -> topicName(s.topicId())), LibrarySettings.column("Name", 200, Site::title), LibrarySettings.column("Website", 340, Site::url)));
        fillSites();
        Button add = button("Add website…", () -> editSite(new Site(0, sites.getSelectionModel().getSelectedItem() == null ? 0 : sites.getSelectionModel().getSelectedItem().topicId(), "", "")));
        Button change = LibrarySettings.forChosen(sites, "Change…", this::editSite);
        Button remove = LibrarySettings.forChosen(sites, "Remove…", s -> {
            if (Dialogs.confirm("Remove " + s.title() + "?", "You can add it again at any time.", "Remove")) changeSites("The website was not removed", () -> news().removeSite(s));
        });
        return new VBox(8, sites, new FlowPane(8, 8, add, button("Suggested websites…", this::suggestSites), change, remove));
    }

    private void changeSites(String failure, Dialogs.Action change) {
        Dialogs.attempt(failure, () -> {
            change.run();
            fillSites();
            window.tree().refresh();
        });
    }

    private void editSite(Site s) {
        Dialogs.attempt("The website was not saved", () -> {
            List<TopicChoice> all = news().topics().stream().map(TopicChoice::new).toList();
            if (all.isEmpty()) {
                Dialogs.info("Add a category first", "Every website belongs to a category.");
                return;
            }
            ChoiceBox<TopicChoice> category = new ChoiceBox<>();
            category.getItems().setAll(all);
            category.setValue(all.stream().filter(t -> t.topic().id() == s.topicId()).findFirst().orElse(all.getFirst()));
            TextField name = new TextField(s.title());
            name.setPromptText("Such as The Hindu");
            TextField address = new TextField(s.url());
            address.setPrefColumnCount(32);
            address.setPromptText("Such as www.thehindu.com");
            Label problem = new Label();
            problem.getStyleClass().add("warning");
            problem.setWrapText(true);
            problem.setMaxWidth(420);
            GridPane grid = new GridPane(12, 8);
            grid.addRow(0, new Label("Category"), category);
            grid.addRow(1, new Label("Name"), name);
            grid.addRow(2, new Label("Website"), address);
            grid.add(problem, 0, 3, 2, 1);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText(s.id() == 0 ? "New website" : "Change the website");
            dialog.getDialogPane().setContent(grid);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
                try {
                    news().save(new Site(s.id(), category.getValue().topic().id(), name.getText(), address.getText()));
                } catch (IllegalArgumentException | java.sql.SQLException x) {
                    problem.setText(x.getMessage());
                    dialog.getDialogPane().getScene().getWindow().sizeToScene();
                    e.consume();
                }
            });
            javafx.application.Platform.runLater(name::requestFocus);
            if (dialog.showAndWait().filter(ButtonType.OK::equals).isPresent()) changeSites("The websites could not be loaded", () -> { });
        });
    }

    private void suggestSites() {
        Dialogs.attempt("The suggestions could not be shown", () -> {
            List<String> have = news().sites().stream().map(Site::url).toList();
            List<Node> all = news().topics();
            VBox boxes = new VBox(8);
            for (var s : NewsService.SUGGESTIONS) {
                // A category that was removed or renamed is not made again.
                if (all.stream().noneMatch(t -> t.title().equals(s.topic()))) continue;
                CheckBox box = new CheckBox(s.toString());
                box.setUserData(s);
                box.setSelected(have.contains(s.website()));
                box.setDisable(box.isSelected());
                boxes.getChildren().add(box);
            }
            if (boxes.getChildren().isEmpty()) {
                Dialogs.info("No suggestions", "SuDasa has suggestions for the categories India, World, Technology, and Law & Governance.");
                return;
            }
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("Choose the websites you want in the tree");
            dialog.getDialogPane().setContent(boxes);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
            if (dialog.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
            changeSites("The websites were not added", () -> {
                for (var n : boxes.getChildren()) {
                    if (!(n instanceof CheckBox b) || !b.isSelected() || b.isDisabled()) continue;
                    var s = (NewsService.Suggestion) b.getUserData();
                    Node topic = all.stream().filter(t -> t.title().equals(s.topic())).findFirst().orElseThrow();
                    news().save(new Site(0, topic.id(), s.title(), s.website()));
                }
            });
        });
    }

    private interface Change { Optional<Source> apply(Source s) throws Exception; }

    private void change(Change change) {
        Source s = list.getSelectionModel().getSelectedItem();
        Dialogs.attempt("The source was not changed", () -> {
            var wanted = change.apply(s);
            if (wanted.isEmpty()) return;
            news().updateSource(wanted.get());
            reload();
        });
    }

    private void reload() throws Exception { list.getItems().setAll(news().sources()); }

    private String topicName(long id) {
        try {
            return window.context().workspace().find(id).map(Node::title).orElse("");
        } catch (java.sql.SQLException e) {
            return "";
        }
    }

    private Optional<TopicChoice> chooseTopic(String question, Long current) throws Exception {
        List<TopicChoice> all = new ArrayList<>(List.of(new TopicChoice(null)));
        news().topics().forEach(t -> all.add(new TopicChoice(t)));
        ChoiceDialog<TopicChoice> dialog = new ChoiceDialog<>(all.stream().filter(t -> t.topic() != null && current != null && t.topic().id() == current)
                .findFirst().orElse(all.getFirst()), all);
        dialog.setTitle("SuDasa");
        dialog.setHeaderText(question);
        dialog.setGraphic(null);
        return dialog.showAndWait();
    }

    private record Wanted(String address, String title, Long topic) { }

    private void addAddress() {
        Dialogs.ask("Address of a news feed, or of a website that has one", "").ifPresent(address -> Dialogs.attempt("The source was not added", () -> {
            var topic = chooseTopic("Does everything from it belong to one category?", null);
            if (topic.isPresent()) add(List.of(new Wanted(address, "", topic.get().topic() == null ? null : Long.valueOf(topic.get().topic().id()))));
        }));
    }

    private void suggest() {
        Dialogs.attempt("The suggestions could not be shown", () -> {
            List<String> have = news().sources().stream().map(Source::url).toList();
            List<Node> topics = news().topics();
            VBox boxes = new VBox(8);
            for (var s : NewsService.SUGGESTIONS) {
                CheckBox box = new CheckBox(s.toString());
                box.setUserData(s);
                boolean there = have.contains(s.url());
                box.setSelected(there);
                box.setDisable(there);
                boxes.getChildren().add(box);
            }
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("Choose the publishers you want to read");
            dialog.getDialogPane().setContent(boxes);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
            if (dialog.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
            add(boxes.getChildren().stream().map(CheckBox.class::cast).filter(b -> b.isSelected() && !b.isDisabled()).map(b -> {
                var s = (NewsService.Suggestion) b.getUserData();
                return new Wanted(s.url(), s.title(), topics.stream().filter(t -> t.title().equals(s.topic())).map(Node::id).findFirst().orElse(null));
            }).toList());
        });
    }

    /** Reads each new source once, away from the window. */
    private void add(List<Wanted> wanted) {
        if (wanted.isEmpty()) return;
        NewsService news = news();
        Task<List<String>> task = new Task<>() {
            @Override protected List<String> call() throws Exception {
                List<String> problems = new ArrayList<>();
                for (Wanted w : wanted) {
                    updateMessage("Reading " + (w.title().isEmpty() ? w.address() : w.title()) + "…");
                    try {
                        news.addSource(w.address(), w.title(), w.topic());
                    } catch (java.io.InterruptedIOException e) {
                        break;
                    } catch (java.io.IOException | IllegalArgumentException e) {
                        problems.add((w.title().isEmpty() ? w.address() : w.title()) + ": " + e.getMessage());
                    }
                }
                return problems;
            }
        };
        status.textProperty().bind(task.messageProperty());
        task.setOnSucceeded(e -> {
            status.textProperty().unbind();
            status.setText(task.getValue().isEmpty() ? "Added" : "Not added. " + String.join(" ", task.getValue()));
            Dialogs.attempt("The sources could not be loaded", this::reload);
        });
        task.setOnFailed(e -> {
            status.textProperty().unbind();
            status.setText("");
            Dialogs.error("The source was not added", task.getException());
        });
        window.start("news-source", task);
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(720);
        label.getStyleClass().add("text-muted");
        return label;
    }

    static Label heading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("title-4");
        return label;
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button(text);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }
}
