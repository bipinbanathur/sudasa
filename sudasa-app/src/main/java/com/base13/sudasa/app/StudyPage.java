package com.base13.sudasa.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.util.Duration;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings.AiChoice;
import com.base13.sudasa.core.ai.AiReply;
import com.base13.sudasa.core.ai.AiRequest;
import com.base13.sudasa.core.ai.AiService;
import com.base13.sudasa.core.knowledge.KnowledgeBase;
import com.base13.sudasa.core.knowledge.KnowledgeBase.Passage;
import com.base13.sudasa.core.study.StudyMode;
import com.base13.sudasa.core.study.StudyService;
import com.base13.sudasa.core.study.StudyService.Entry;

/** One subject or topic: search the study folders, ask the teacher, and keep questions and answers. */
final class StudyPage implements Page {

    private static final int FOUND = 12;
    private static final int TICKED = 6;
    private static final int SHORT = 320;

    private record Place(String path, String label) {
        @Override public String toString() { return label; }
    }

    private final MainWindow window;
    private final long topicId;
    private final BorderPane root = new BorderPane();
    private final Label title = new Label();
    private final TextArea question = new TextArea();
    private final ComboBox<StudyMode> mode = new ComboBox<>();
    private final ComboBox<Place> place = new ComboBox<>();
    private final CheckMenuItem earlier = new CheckMenuItem("Include my last 3 answers here");
    private final Button ask = new Button();
    private final Button stop = button("Stop", this::stop);
    private final Hyperlink setUp = new Hyperlink();
    private final Label level = new Label();
    private final MenuButton folders = menu("Folders");
    private final ToggleButton read = new ToggleButton("Read");
    private final ToggleButton questions = new ToggleButton("Questions");
    private final ToggleButton research = new ToggleButton("Research notes");
    private final NotesPane notes;
    private final StudyReader reader;
    private final VBox head;
    private final SplitPane answers;
    private final Label cost = new Label();
    private final Label found = new Label("Write a question, then find it in your documents.");
    private final VBox passages = new VBox(12);
    private final Map<Passage, CheckBox> boxes = new LinkedHashMap<>();
    private final ListView<Entry> past = new ListView<>();
    private final Preview answer;
    private final FlowPane answerActions = new FlowPane(8, 8);
    private final PauseTransition estimate = new PauseTransition(Duration.millis(300));

    private Node topic;
    private boolean filling;
    private Entry shown;
    private AtomicBoolean stopped;
    private Thread asking;

    StudyPage(MainWindow window, Node topic) {
        this.window = window;
        this.topicId = topic.id();
        this.topic = topic;
        answer = new Preview(window.context().paths().documents(), window::openLink);

        title.getStyleClass().add("title-3");
        level.getStyleClass().addAll("text-small", "text-muted");
        reader = new StudyReader(window, (text, parts) -> learn(text, () -> parts));
        ToggleGroup views = new ToggleGroup();
        for (ToggleButton b : List.of(read, questions, research)) {
            b.setToggleGroup(views);
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setOnAction(e -> view(b));
        }
        read.getStyleClass().add("left-pill");
        questions.getStyleClass().add("center-pill");
        research.getStyleClass().add("right-pill");
        notes = new NotesPane(window, "New note…", new NotesPane.Source() {
            @Override public List<Node> notes() throws Exception { return studies().notes(StudyPage.this.topic); }
            @Override public Node add() throws Exception {
                var name = Dialogs.ask("New note in " + StudyPage.this.topic.title(), "");
                return name.isEmpty() ? null : window.context().workspace().createDocument(StudyPage.this.topic, name.get());
            }
            @Override public boolean movable() { return true; }
            @Override public String place(Node note) { return placeOf(note.parentId()); }
        });
        Button learn = button("Learn with AI…", () -> learn(lesson(), this::lessonPassages));
        learn.getStyleClass().add("accent");
        learn.disableProperty().bind(window.ai().running());
        HBox names = new HBox(8, title, level, space());
        names.setAlignment(Pos.BASELINE_LEFT);
        FlowPane tools = row(new HBox(read, questions, research), learn, menu("Learn in my own chat", item("Copy the lesson request for Claude or ChatGPT", () -> window.ai().copy(() -> request(lesson(), lessonPassages()))),
                item("Paste the answer", () -> window.ai().paste(() -> request(lesson(), lessonPassages()), (text, by) -> learned(topic, lesson(), lessonPassagesOrNone(), text, by)))),
                folders, button("Teaching instructions", this::openInstructions));

        question.setPromptText("What do you want to study?  (Ctrl+Enter finds it in your documents)");
        question.setWrapText(true);
        question.setPrefRowCount(2);
        question.setMinHeight(Region.USE_PREF_SIZE);
        question.textProperty().addListener((o, a, b) -> estimate.playFromStart());
        question.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && e.isShortcutDown()) {
                e.consume();
                find();
            }
        });
        mode.getItems().setAll(StudyMode.values());
        mode.setValue(StudyMode.TEACHER);
        mode.valueProperty().addListener((o, a, b) -> estimate.playFromStart());
        place.setMaxWidth(260);
        earlier.setOnAction(e -> estimate.playFromStart());
        estimate.setOnFinished(e -> updateAsking());

        Button find = button("Find in my documents", this::find);
        find.getStyleClass().add("accent");
        FlowPane finding = row(find, new Label("in"), place, button("Keep as open question", this::keep));
        ask.setOnAction(e -> ask());
        ask.setMinWidth(Region.USE_PREF_SIZE);
        setUp.setOnAction(e -> window.openSettings().select("AI"));
        cost.getStyleClass().addAll("text-small", "text-muted");
        cost.setWrapText(true);
        FlowPane teaching = row(new Label("Answer as"), mode, ask, stop, setUp,
                menu("Use my own chat", item("Copy everything for Claude or ChatGPT", this::copyRequest), item("Paste the answer", this::pasteAnswer)),
                menu("More", item("See what is sent", this::showRequest), earlier));
        running(false);
        VBox top = new VBox(10, names, tools);
        top.setPadding(new Insets(16, 20, 12, 20));
        head = new VBox(10, question, finding, teaching, cost);
        head.setPadding(new Insets(0, 20, 12, 20));

        found.getStyleClass().add("text-muted");
        found.setWrapText(true);
        VBox results = new VBox(10, heading("From your documents"), found, passages);
        results.setPadding(new Insets(12, 16, 20, 20));
        ScrollPane scroll = new ScrollPane(results);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);

        past.setPlaceholder(new Label("No questions yet"));
        past.setCellFactory(v -> new EntryCell());
        past.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> { if (!filling && b != null) show(b); });
        VBox history = new VBox(8, heading("Questions here and in everything inside"), past);
        history.setPadding(new Insets(12, 16, 12, 20));
        VBox.setVgrow(past, Priority.ALWAYS);
        SplitPane left = new SplitPane(scroll, history);
        left.setOrientation(Orientation.VERTICAL);
        left.setDividerPositions(0.64);

        answerActions.setPadding(new Insets(12, 20, 8, 20));
        BorderPane right = new BorderPane(answer.view());
        right.setTop(answerActions);
        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.45);
        answers = split;
        root.setTop(new VBox(top, head));
        showWelcome();
        view(true);
    }

    /** Shows the folders and documents, or the questions. */
    void view(boolean reading) { view(reading ? read : questions); }

    private void view(ToggleButton wanted) {
        wanted.setSelected(true);
        head.setVisible(wanted == questions);
        head.setManaged(wanted == questions);
        if (wanted == research) notes.refresh();
        root.setCenter(wanted == read ? reader.root() : wanted == questions ? answers : notes.root());
    }

    void showNote(Node note) {
        view(research);
        notes.show(note);
    }

    NotesPane notes() { return notes; }

    @Override public boolean save() { return notes.save(); }

    /** The name of the topic inside this one where something is kept. Empty when it is this one. */
    private String placeOf(long node) {
        try {
            return node == topicId ? "" : window.context().workspace().find(node).map(Node::title).orElse("");
        } catch (java.sql.SQLException e) {
            return "";
        }
    }

    /** Where to look: the folders of this topic, or all study folders. Folders of Reference are left out. */
    private List<Path> scope() throws java.sql.SQLException {
        List<Path> here = studies().scope(topic);
        return here.isEmpty() ? window.context().studyFolders() : here;
    }

    private interface Passages { List<Passage> find() throws Exception; }

    private String lesson() {
        try {
            return studies().lesson(topic);
        } catch (java.sql.SQLException e) {
            return "Teach me " + topic.title() + ".";
        }
    }

    /** What the user's own documents say on the topic, to go along with the request for a lesson. */
    private List<Passage> lessonPassages() throws Exception {
        return window.context().knowledge().search(topic.title(), scope(), 8);
    }

    private List<Passage> lessonPassagesOrNone() {
        try {
            return lessonPassages();
        } catch (Exception e) {
            return List.of();
        }
    }

    private AiRequest request(String text, List<Passage> parts) throws Exception {
        return studies().request(topic, StudyMode.EXPERT, text, parts, List.of(), window.context().settings().aiChoice());
    }

    /** Asks for a lesson, after the user has seen what goes along and what it costs. */
    private void learn(String text, Passages from) {
        Node where = topic;
        Dialogs.attempt("Nothing was sent", () -> {
            List<Passage> parts = from.find();
            window.ai().ask(parts.isEmpty() ? "The name of the topic" : "The name of the topic, " + (parts.size() == 1 ? "1 passage" : parts.size() + " passages") + " from your documents",
                    () -> request(text, parts), (answer, by) -> learned(where, text, parts, answer, by));
        });
    }

    void learned(Node where, String text, List<Passage> parts, String answer, String by) {
        Dialogs.attempt("The lesson was not kept", () -> {
            Entry entry = studies().addAnswered(where, StudyMode.EXPERT, text, answer, StudyService.sources(parts), by);
            show(entry);
            refresh();
            window.status("The lesson is kept in this topic");
        });
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Link a folder to " + topic.title());
        Dialogs.attempt("The folder was not linked", () -> {
            List<Path> known = window.context().studyFolders();
            if (!known.isEmpty() && Files.isDirectory(known.getFirst())) chooser.setInitialDirectory(known.getFirst().toFile());
            java.io.File chosen = chooser.showDialog(root.getScene().getWindow());
            if (chosen != null) link(chosen.toPath());
        });
    }

    void link(Path folder) throws Exception {
        studies().link(topic, folder.toString());
        refresh();
        window.tree().refresh();
        window.knowledge().start();
        window.status("Linked. Its documents are in the tree under " + topic.title() + ".");
    }

    private void fillMenus() throws Exception {
        StudyService.Level here = studies().level(topic);
        level.setText(here == null ? "" : here.toString());
        folders.getItems().setAll(item("Link a folder…", this::chooseFolder));
        for (Path p : studies().folders(topic)) {
            folders.getItems().add(item("Unlink " + p, () -> {
                if (Dialogs.attempt("The folder was not unlinked", () -> studies().unlink(topic, p))) {
                    refresh();
                    window.tree().refresh();
                    window.knowledge().start();
                }
            }));
        }
    }

    StudyReader reader() { return reader; }

    BorderPane root() { return root; }
    Node topic() { return topic; }
    TextArea question() { return question; }
    Button askButton() { return ask; }
    Entry shown() { return shown; }
    Preview answer() { return answer; }
    Map<Passage, CheckBox> boxes() { return boxes; }

    @Override public void style(boolean dark, int fontSize) {
        answer.style(dark, fontSize);
        reader.preview().style(dark, fontSize);
        notes.style(dark, fontSize);
    }

    @Override public void refresh() {
        Dialogs.attempt("The topic could not be loaded", () -> {
            var now = window.context().workspace().find(topicId);
            if (now.isEmpty()) return;
            topic = now.get();
            String above = window.context().workspace().location(topic);
            title.setText(topic.title());
            title.setTooltip(new javafx.scene.control.Tooltip(above.isEmpty() ? topic.title() : above + " › " + topic.title()));
            filling = true;
            try {
                fillMenus();
                reader.refresh(topic);
                fillPlaces();
                fillPast();
                if (research.isSelected()) notes.refresh();
            } finally {
                filling = false;
            }
            updateAsking();
        });
    }

    private void fillPlaces() throws Exception {
        List<Path> scope = studies().scope(topic);
        List<Place> places = new ArrayList<>();
        if (!scope.isEmpty()) places.add(new Place("", "the folders of this topic"));
        places.add(new Place("*", "all study folders"));
        for (Path p : window.context().knowledge().folders(scope.isEmpty() ? window.context().studyFolders() : scope)) {
            places.add(new Place(p.toString(), (p.getParent() == null || p.getParent().getFileName() == null ? "" : p.getParent().getFileName() + " › ") + p.getFileName()));
        }
        Place before = place.getValue();
        place.getItems().setAll(places);
        place.setValue(places.stream().filter(p -> before != null && p.path().equals(before.path())).findFirst().orElse(places.getFirst()));
        if (window.context().studyFolders().isEmpty()) found.setText("Link a folder to this topic with Folders, or add your study folders in Settings, to search them here.");
    }

    private void fillPast() throws Exception {
        List<Entry> entries = window.context().studies().entriesInside(topic);
        if (!entries.equals(past.getItems())) past.getItems().setAll(entries);
        if (shown != null) past.getSelectionModel().select(shown);
    }

    private StudyService studies() { return window.context().studies(); }

    /** Searches the study folders. Nothing leaves the computer. */
    void find() {
        String text = question.getText().strip();
        if (text.isEmpty()) {
            window.status("Write a question first");
            return;
        }
        KnowledgeBase knowledge = window.context().knowledge();
        view(false);
        List<Path> in;
        try {
            in = place.getValue() == null || place.getValue().path().isEmpty() ? scope() : place.getValue().path().equals("*") ? window.context().studyFolders() : List.of(Path.of(place.getValue().path()));
        } catch (java.sql.SQLException e) {
            Dialogs.error("The search did not finish", e);
            return;
        }
        Task<List<Passage>> task = new Task<>() {
            @Override protected List<Passage> call() throws Exception { return knowledge.search(text, in, FOUND); }
        };
        task.setOnSucceeded(e -> showPassages(task.getValue()));
        task.setOnFailed(e -> Dialogs.error("The search did not finish", task.getException()));
        found.setText("Searching…");
        window.start("study-search", task);
    }

    private void showPassages(List<Passage> list) {
        passages.getChildren().clear();
        boxes.clear();
        found.setText(list.isEmpty() ? "Nothing found. Try other words, or check Settings, under Knowledge base."
                : "Ticked passages go along when you ask. Numbers match the ones in the answer.");
        for (Passage p : list) {
            CheckBox box = new CheckBox(p.source());
            box.setSelected(boxes.size() < TICKED);
            box.setWrapText(true);
            box.getStyleClass().add("text-bold");
            box.setOnAction(e -> ticked());
            boxes.put(p, box);
            Label text = new Label(shortened(flowing(p)));
            text.setWrapText(true);
            text.setMinHeight(Region.USE_PREF_SIZE);
            HBox links = new HBox(12);
            if (flowing(p).length() > SHORT) {
                Hyperlink more = new Hyperlink("Show all");
                more.setOnAction(e -> {
                    boolean all = more.getText().equals("Show all");
                    text.setText(all ? flowing(p) : shortened(flowing(p)));
                    more.setText(all ? "Show less" : "Show all");
                });
                links.getChildren().add(more);
            }
            Hyperlink open = new Hyperlink("Open the document");
            open.setOnAction(e -> {
                if (Files.exists(p.file())) window.openPath(p.file());
                else window.status("That document is no longer there");
            });
            links.getChildren().add(open);
            passages.getChildren().add(new VBox(4, box, text, links));
        }
        ticked();
    }

    /** PDFs end every printed line with a line break; joined, the text reads better. */
    static String flowing(Passage p) { return p.text().replaceAll("(?<![.:;?!।])\\R", " "); }

    private static String shortened(String text) { return text.length() <= SHORT ? text : text.substring(0, text.lastIndexOf(' ', SHORT) > 0 ? text.lastIndexOf(' ', SHORT) : SHORT) + " …"; }

    private List<Passage> chosen() { return boxes.entrySet().stream().filter(e -> e.getValue().isSelected()).map(Map.Entry::getKey).toList(); }

    private void ticked() {
        int number = 0;
        for (var e : boxes.entrySet()) e.getValue().setText((e.getValue().isSelected() ? "[" + ++number + "] " : "") + e.getKey().source());
        updateAsking();
    }

    private AiRequest request() throws Exception {
        if (question.getText().isBlank()) throw new IllegalArgumentException("Please write a question first.");
        List<Entry> before = new ArrayList<>();
        if (earlier.isSelected()) {
            // Newest first in the list; the conversation goes oldest first.
            studies().entries(topic).stream().filter(e -> !e.open()).limit(3).forEach(before::addFirst);
        }
        return studies().request(topic, mode.getValue(), question.getText(), chosen(), before, window.context().settings().aiChoice());
    }

    private void updateAsking() {
        Dialogs.attempt("The AI settings could not be read", () -> {
            AiChoice choice = window.context().settings().aiChoice();
            String missing = window.context().ai().missing();
            ask.setText(choice == AiChoice.LOCAL ? "Ask the local model" : choice == AiChoice.OFF ? "Ask the teacher" : "Ask " + choice);
            ask.setDisable(missing != null || asking != null || question.getText().isBlank());
            setUp.setText(choice == AiChoice.OFF ? "Turn on AI" : "Finish setting up " + choice);
            setUp.setVisible(missing != null);
            setUp.setManaged(missing != null);
            if (asking != null) return;
            if (question.getText().isBlank()) {
                cost.setText("Searching your documents is free and stays on this computer.");
                return;
            }
            int count = chosen().size();
            String size = window.context().ai().estimate(request());
            cost.setText("Asking sends your question, " + (count == 1 ? "1 passage" : count + " passages") + " and your instructions: " + size + ".");
        });
    }

    private void running(boolean is) {
        stop.setVisible(is);
        stop.setManaged(is);
        ask.setVisible(!is);
        ask.setManaged(!is);
    }

    void ask() {
        if (asking != null) return;
        Dialogs.attempt("The question was not sent", () -> {
            AiRequest request = request();
            AiService ai = window.context().ai();
            StudyService studies = studies();
            Node where = topic;
            StudyMode as = mode.getValue();
            String text = question.getText().strip();
            String sources = StudyService.sources(chosen());
            AiChoice choice = window.context().settings().aiChoice();
            String model = window.context().settings().aiModel(choice);
            AtomicBoolean stopNow = new AtomicBoolean();
            StringBuffer received = new StringBuffer();
            Task<Entry> task = new Task<>() {
                @Override protected Entry call() throws Exception {
                    try {
                        AiReply reply = ai.ask(request, received::append, () -> stopNow.get() || Thread.currentThread().isInterrupted());
                        return studies.addAnswered(where, as, text, reply.text() + (reply.complete() ? "" : "\n\n*The answer was cut off because it became too long.*"),
                                sources, by(choice, reply.model()));
                    } catch (java.io.IOException e) {
                        // What has arrived is already paid for, so it is kept.
                        boolean wanted = stopNow.get() || Thread.interrupted();
                        Entry part = received.toString().isBlank() ? null : studies.addAnswered(where, as, text,
                                received + "\n\n*This answer stopped before the end.*", sources, by(choice, model));
                        if (wanted || part != null) {
                            if (!wanted) Platform.runLater(() -> Dialogs.error("The answer is not complete", e));
                            return part;
                        }
                        throw e;
                    }
                }
            };
            PauseTransition draw = new PauseTransition(Duration.millis(300));
            int[] drawn = {0};
            draw.setOnFinished(e -> {
                if (received.length() != drawn[0]) {
                    drawn[0] = received.length();
                    answer.update(received.toString());
                }
                draw.playFromStart();
            });
            Runnable done = () -> {
                draw.stop();
                asking = null;
                running(false);
                updateAsking();
            };
            task.setOnSucceeded(e -> {
                done.run();
                Entry entry = task.getValue();
                window.status(entry == null ? "Stopped" : "Answer kept in this topic");
                if (entry != null) show(entry);
                else showWelcome();
                refresh();
            });
            task.setOnFailed(e -> {
                done.run();
                showWelcome();
                window.status("No answer");
                Dialogs.error("There is no answer", task.getException());
            });
            shown = null;
            past.getSelectionModel().clearSelection();
            answerActions.getChildren().setAll(new Label("The answer is being written…"));
            answer.update("");
            stopped = stopNow;
            running(true);
            window.status("Waiting for the answer…");
            asking = window.start("ask", task);
            updateAsking();
            draw.play();
        });
    }

    private static String by(AiChoice choice, String model) { return choice == AiChoice.LOCAL ? model + " on this computer" : choice + " (" + model + ")"; }

    private void stop() {
        if (asking == null) return;
        stopped.set(true);
        asking.interrupt();
    }

    private void keep() {
        Dialogs.attempt("The question was not kept", () -> {
            Entry entry = studies().addOpen(topic, mode.getValue(), question.getText());
            window.status("Question kept");
            show(entry);
            refresh();
        });
    }

    private void showRequest() {
        Dialogs.attempt("The text could not be shown", () -> {
            AiChoice choice = window.context().settings().aiChoice();
            TextArea text = new TextArea(StudyService.asText(request()));
            text.setEditable(false);
            text.setWrapText(true);
            text.setPrefSize(720, 480);
            Dialog<Void> dialog = new Dialog<>();
            dialog.setTitle("SuDasa");
            dialog.setHeaderText(switch (choice) {
                case OFF -> "AI is off, so nothing is sent. This is what would go along.";
                case LOCAL -> "This goes to the model on this computer, at " + window.context().settings().localAddress();
                default -> "This goes to " + choice + " when you ask";
            });
            dialog.getDialogPane().setContent(text);
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            dialog.setResizable(true);
            dialog.initOwner(root.getScene().getWindow());
            dialog.showAndWait();
        });
    }

    /** For people who use Claude or ChatGPT in the browser: no key and no extra cost. */
    private void copyRequest() {
        Dialogs.attempt("The text was not copied", () -> {
            copy(StudyService.asText(request()));
            window.status("Copied. Paste it into Claude or ChatGPT, copy the answer, then choose Paste the answer.");
        });
    }

    private void pasteAnswer() {
        Dialogs.attempt("The answer was not added", () -> {
            String text = Clipboard.getSystemClipboard().getString();
            if (text == null || text.isBlank()) throw new IllegalArgumentException("Copy the answer first, then try again.");
            if (text.strip().equals(StudyService.asText(request()).strip())) {
                throw new IllegalArgumentException("The copied text is still the question. Copy the answer first, then try again.");
            }
            show(studies().addAnswered(topic, mode.getValue(), question.getText(), text, StudyService.sources(chosen()), "an AI chat, pasted by you"));
            window.status("Answer kept in this topic");
            refresh();
        });
    }

    /** Shows a question from this topic. An open one also goes back into the question box. */
    void show(Entry entry) {
        if (asking != null) return;
        view(false);
        shown = entry;
        answer.update(StudyService.asMarkdown(entry));
        if (entry.open()) {
            question.setText(entry.question());
            mode.setValue(entry.mode());
        }
        Button note = button("Save as note", () -> Dialogs.attempt("The note was not saved", () -> window.show(studies().saveAsNote(window.context().workspace().find(entry.topicId()).orElse(topic), entry))));
        Button again = button("Use this question", () -> {
            question.setText(entry.question());
            mode.setValue(entry.mode());
            question.requestFocus();
        });
        Button post = button("Make a post…", () -> window.makePost(entry.question().lines().findFirst().orElse(""), StudyService.asMarkdown(entry), entry.sources()));
        Button copy = button("Copy", () -> {
            copy(StudyService.asMarkdown(entry));
            window.status("Copied");
        });
        Button delete = button("Delete…", () -> {
            if (!Dialogs.confirm("Delete this question?", entry.open() ? "This can't be undone." : "Its answer goes too. This can't be undone.", "Delete")) return;
            Dialogs.attempt("The question was not deleted", () -> {
                studies().delete(entry);
                showWelcome();
                refresh();
            });
        });
        answerActions.getChildren().setAll(entry.open() ? List.of(delete) : List.of(note, post, again, copy, delete));
    }

    private void showWelcome() {
        shown = null;
        answerActions.getChildren().clear();
        answer.update("""
                ### How to study here

                1. Under **Read**, go through the folders of this topic. Link them with **Folders**.
                2. Write a question and choose **Find in my documents**. This works offline and is free.
                3. Read the passages. Untick any that don't help.
                4. To have it explained, choose who should answer and ask. Or choose **Use my own chat** to copy everything into Claude or ChatGPT and paste the answer back.

                **Learn with AI** gives a full lesson on the topic, like an expert teacher: what, why, who, when, where and how.

                Answers stay in this topic. **Save as note** turns one into a note that you can edit under **Research notes**.
                """);
    }

    private void openInstructions() {
        Dialogs.attempt("The instructions could not be opened", () -> window.openInstruction(studies().instructionsFor(topic)));
    }

    private static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static Label heading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("text-bold");
        return label;
    }

    private static FlowPane row(javafx.scene.Node... nodes) {
        FlowPane row = new FlowPane(8, 8, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Region space() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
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

    private final class EntryCell extends ListCell<Entry> {
        EntryCell() { setPrefWidth(0); }

        @Override protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setText(empty || entry == null ? null : (entry.open() ? "Open: " : "") + entry.question().lines().findFirst().orElse("") + (placeOf(entry.topicId()).isEmpty() ? "" : "  ·  " + placeOf(entry.topicId())));
        }
    }
}
