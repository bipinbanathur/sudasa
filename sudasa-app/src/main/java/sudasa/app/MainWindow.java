package sudasa.app;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import sudasa.core.AppContext;
import sudasa.core.MarkdownRenderer;
import sudasa.core.Node;
import sudasa.core.PlanItem;
import sudasa.core.Settings.Theme;

/** The main window: activities on the left, tabs on the right. */
final class MainWindow {

    private final AppContext context;
    private final Consumer<String> browser;
    private final BorderPane root = new BorderPane();
    private final TabPane tabs = new TabPane();
    private final NavigationTree tree;
    private final HomePage home;
    private final Label status = new Label("Ready");
    private final Label path = new Label();
    private final Set<Thread> working = ConcurrentHashMap.newKeySet();
    private final KnowledgeUpdates knowledge = new KnowledgeUpdates(this);
    private final TextField search = new TextField();

    MainWindow(AppContext context, Consumer<String> browser) {
        this.context = context;
        this.browser = browser;
        this.tree = new NavigationTree(this);
        this.home = new HomePage(this);

        search.setPromptText("Search everything (Ctrl+K)");
        search.setPrefColumnCount(26);
        search.setOnAction(e -> runSearch(search.getText()));
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        ToolBar bar = new ToolBar(button("Home", "Home page", this::openHome),
                button("New document", "Ctrl+N", tree::newDocument),
                button("New activity", "Add your own activity to the tree", tree::newActivity),
                space, search, button("Settings", "Ctrl+,", () -> openSettings()));

        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        tabs.setTabDragPolicy(TabPane.TabDragPolicy.REORDER);
        tabs.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (page(was) != null) page(was).save();
            tabChanged(now);
        });
        SplitPane split = new SplitPane(tree.view(), tabs);
        split.setDividerPositions(0.22);
        SplitPane.setResizableWithParent(tree.view(), false);

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label reading = new Label();
        reading.textProperty().bind(knowledge.status());
        reading.visibleProperty().bind(knowledge.running());
        HBox footer = new HBox(12, status, gap, reading, path);
        footer.getStyleClass().add("status-bar");
        footer.setPadding(new Insets(5, 12, 5, 12));
        root.setTop(bar);
        root.setCenter(split);
        root.setBottom(footer);
        tree.refresh();
        openHome();
        knowledge.start();
    }

    BorderPane root() { return root; }
    AppContext context() { return context; }
    NavigationTree tree() { return tree; }
    TabPane tabs() { return tabs; }
    KnowledgeUpdates knowledge() { return knowledge; }

    /** Runs long work away from the window. Work that is still going is stopped before the data is closed or replaced. */
    Thread start(String name, Task<?> task) {
        Thread thread = Thread.ofPlatform().daemon().name(name).unstarted(() -> {
            try {
                task.run();
            } finally {
                working.remove(Thread.currentThread());
            }
        });
        working.add(thread);
        thread.start();
        return thread;
    }

    void stopWork() {
        List<Thread> threads = List.copyOf(working);
        threads.forEach(Thread::interrupt);
        for (Thread t : threads) {
            try {
                t.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    void status(String message) { status.setText(message); }
    String status() { return status.getText(); }

    void attach(Scene scene) {
        scene.getStylesheets().add(MainWindow.class.getResource("sudasa.css").toExternalForm());
        shortcut(scene, KeyCode.N, tree::newDocument);
        shortcut(scene, KeyCode.K, search::requestFocus);
        shortcut(scene, KeyCode.COMMA, () -> openSettings());
        shortcut(scene, KeyCode.S, () -> { if (saveAll()) status("Saved"); });
        shortcut(scene, KeyCode.W, () -> {
            Tab tab = tabs.getSelectionModel().getSelectedItem();
            if (tab != null && canClose(tab)) tabs.getTabs().remove(tab);
        });
        scene.windowProperty().addListener((o, a, window) -> {
            if (window != null) window.focusedProperty().addListener((p, was, is) -> {
                if (is) editors().forEach(MarkdownEditor::reloadIfChangedOutside);
                else saveAll();
            });
        });
        applyAppearance();
    }

    private static void shortcut(Scene scene, KeyCode key, Runnable action) {
        scene.getAccelerators().put(new KeyCodeCombination(key, KeyCombination.SHORTCUT_DOWN), action);
    }

    private static Button button(String text, String hint, Runnable action) {
        Button b = new Button(text);
        b.setTooltip(new Tooltip(hint));
        b.setOnAction(e -> action.run());
        return b;
    }

    void applyAppearance() {
        Dialogs.attempt("The appearance could not be applied", () -> {
            boolean dark = context.settings().theme() == Theme.DARK;
            int size = context.settings().fontSize();
            Application.setUserAgentStylesheet(dark ? new PrimerDark().getUserAgentStylesheet() : new PrimerLight().getUserAgentStylesheet());
            root.setStyle("-fx-font-size: " + size + "px;");
            editors().forEach(e -> e.style(dark, size));
            pages().forEach(p -> p.style(dark, size));
        });
    }

    // Tabs. Each tab's user data says what it shows: a document id, a MarkdownEditor key or a page name.

    private Tab findTab(Object key) {
        return tabs.getTabs().stream().filter(t -> key.equals(t.getUserData())).findFirst().orElse(null);
    }

    private Tab addTab(Object key, String title, javafx.scene.Node content) {
        Tab tab = new Tab(title, content);
        tab.setUserData(key);
        tab.setOnCloseRequest(e -> { if (!canClose(tab)) e.consume(); });
        tabs.getTabs().add(tab);
        tabs.getSelectionModel().select(tab);
        return tab;
    }

    private boolean canClose(Tab tab) {
        if (page(tab) != null) return page(tab).save();
        MarkdownEditor editor = editor(tab);
        return editor == null || editor.save() || Dialogs.confirm("This document could not be saved",
                "If you close it now, your latest changes are lost.", "Close anyway");
    }

    private static MarkdownEditor editor(Tab tab) {
        return tab != null && tab.getContent() != null
                && tab.getContent().getProperties().get(MarkdownEditor.class) instanceof MarkdownEditor e ? e : null;
    }

    private Stream<MarkdownEditor> editors() {
        return tabs.getTabs().stream().map(MainWindow::editor).filter(java.util.Objects::nonNull);
    }

    private void tabChanged(Tab tab) {
        path.setText("");
        if (tab == null) return;
        if ("home".equals(tab.getUserData())) home.refresh();
        if (page(tab) != null) page(tab).refresh();
        Long id = item(tab);
        if (id != null) {
            Dialogs.attempt("The location could not be shown", () -> {
                var node = context.workspace().find(id);
                if (node.isPresent()) path.setText(context.workspace().location(node.get()));
            });
        }
    }

    void openHome() {
        Tab tab = findTab("home");
        if (tab == null) addTab("home", "Home", home.root());
        else tabs.getSelectionModel().select(tab);
    }

    SettingsPage openSettings() {
        Tab tab = findTab("settings");
        if (tab != null) {
            tabs.getSelectionModel().select(tab);
            return (SettingsPage) tab.getContent().getProperties().get(SettingsPage.class);
        }
        SettingsPage page = new SettingsPage(this);
        page.root().getProperties().put(SettingsPage.class, page);
        addTab("settings", "Settings", page.root());
        return page;
    }

    /** Opens what the tree item stands for: a document or a built-in page. Plain folders open nothing. */
    void open(Node node) {
        if (node.isDocument()) openDocument(node);
        else if (node.view() == null) return;
        else if (node.view().equals("studies.topic")) openStudy(node);
        else if (node.view().startsWith("studies.")) openStudyList(node.view());
        else openPlans(node.view());
    }

    PlansPage openPlans(String view) {
        Tab tab = findTab(view);
        if (tab != null) {
            tabs.getSelectionModel().select(tab);
            return (PlansPage) page(tab);
        }
        PlansPage page = new PlansPage(this, view);
        page.root().getProperties().put(Page.class, page);
        addTab(view, page.title(), page.root());
        return page;
    }

    private record StudyKey(long topic) { }

    StudyPage openStudy(Node topic) {
        StudyKey key = new StudyKey(topic.id());
        Tab tab = findTab(key);
        if (tab != null) {
            tabs.getSelectionModel().select(tab);
            return (StudyPage) page(tab);
        }
        StudyPage page = new StudyPage(this, topic);
        page.root().getProperties().put(Page.class, page);
        Dialogs.attempt("The appearance could not be applied",
                () -> page.style(context.settings().theme() == Theme.DARK, context.settings().fontSize()));
        addTab(key, topic.title(), page.root());
        return page;
    }

    private void openStudyList(String view) {
        Tab tab = findTab(view);
        if (tab != null) {
            tabs.getSelectionModel().select(tab);
            return;
        }
        StudyListPage page = new StudyListPage(this, view);
        page.root().getProperties().put(Page.class, page);
        addTab(view, page.title(), page.root());
    }

    /** Opens one of the user's own files in the program Windows uses for it. */
    void openFile(java.nio.file.Path file) { browser.accept(file.toUri().toString()); }

    private Stream<Page> pages() { return tabs.getTabs().stream().map(MainWindow::page).filter(java.util.Objects::nonNull); }

    void openPlan(PlanItem item) { openPlans(PlansPage.ALL).reveal(item.id()); }

    private static Page page(Tab tab) {
        return tab != null && tab.getContent() != null
                && tab.getContent().getProperties().get(Page.class) instanceof Page p ? p : null;
    }

    void openDocument(Node node) {
        Tab open = findTab(node.id());
        if (open != null) {
            tabs.getSelectionModel().select(open);
            return;
        }
        Dialogs.attempt("The document could not be opened", () -> {
            var file = context.workspace().documents().resolve(node.file());
            if (!java.nio.file.Files.exists(file)) {
                throw new java.io.IOException("Its file is missing: " + file);
            }
            openEditor(node.id(), node.title(), file, () -> Dialogs.attempt("The change time was not recorded",
                    () -> context.workspace().touch(node)));
        });
    }

    void openInstruction(sudasa.core.InstructionFiles.Entry entry) {
        Tab open = findTab(entry.file());
        if (open != null) tabs.getSelectionModel().select(open);
        else Dialogs.attempt("The file could not be opened", () -> openEditor(entry.file(), entry.label(), entry.file(), () -> { }));
    }

    private void openEditor(Object key, String title, java.nio.file.Path file, Runnable afterSave) throws Exception {
        MarkdownEditor editor = new MarkdownEditor(file, context.settings().viewMode(), new MarkdownEditor.Host() {
            @Override public void status(String message) { MainWindow.this.status(message); }
            @Override public void openLink(String link) { MainWindow.this.openLink(link); }
            @Override public void saved() { afterSave.run(); }
        });
        editor.root().getProperties().put(MarkdownEditor.class, editor);
        editor.style(context.settings().theme() == Theme.DARK, context.settings().fontSize());
        addTab(key, title, editor.root());
        status("Ready");
    }

    void openLink(String link) {
        if (link.startsWith(MarkdownRenderer.LINK_SCHEME + ":")) {
            Dialogs.attempt("The link could not be opened", () -> {
                long id;
                try {
                    id = Long.parseLong(link.substring(MarkdownRenderer.LINK_SCHEME.length() + 1));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("This link is not complete.");
                }
                Node node = context.workspace().find(id)
                        .orElseThrow(() -> new IllegalArgumentException("The item this link points to was deleted."));
                show(node);
            });
        } else if (link.matches("(?i)(https?|mailto):.*")) {
            browser.accept(link);
        } else {
            status("Only web links and links to SuDasa items can be opened here");
        }
    }

    void show(Node node) {
        tree.refresh(node.id());
        open(node);
    }

    /** The tree item a tab shows, or null. */
    private static Long item(Tab tab) {
        return tab.getUserData() instanceof Long id ? id : tab.getUserData() instanceof StudyKey key ? Long.valueOf(key.topic()) : null;
    }

    void titlesChanged() {
        Dialogs.attempt("The tab titles could not be updated", () -> {
            for (Tab tab : tabs.getTabs()) {
                Long id = item(tab);
                if (id != null) context.workspace().find(id).ifPresent(n -> tab.setText(n.title()));
            }
            tabChanged(tabs.getSelectionModel().getSelectedItem());
        });
    }

    /** Closes tabs whose document was deleted. */
    void closeMissing() {
        Dialogs.attempt("The tabs could not be updated", () -> {
            for (Tab tab : List.copyOf(tabs.getTabs())) {
                Long id = item(tab);
                if (id != null && context.workspace().find(id).isEmpty()) tabs.getTabs().remove(tab);
            }
        });
    }

    boolean saveAll() {
        boolean ok = true;
        for (MarkdownEditor editor : editors().toList()) ok &= editor.save();
        for (Page page : pages().toList()) ok &= page.save();
        return ok;
    }

    boolean readyToClose() {
        return saveAll() || Dialogs.confirm("Some documents could not be saved",
                "If you close SuDasa now, your latest changes are lost.", "Close anyway");
    }

    /** After a restore, nothing that was open is still valid. */
    void reloadEverything() {
        tabs.getTabs().clear();
        tree.refresh();
        openHome();
        applyAppearance();
        knowledge.start();
    }

    void runSearch(String text) {
        if (text.isBlank()) return;
        saveAll();
        Task<List<Hit>> task = new Task<>() {
            @Override protected List<Hit> call() throws Exception {
                List<Hit> hits = new ArrayList<>();
                context.plans().search(text, 100).forEach(h -> hits.add(new Hit(h.item().title(),
                        "Plans · " + h.item().type() + " · " + h.item().status(), h.excerpt(), () -> openPlan(h.item()))));
                context.workspace().search(text, 200).forEach(h -> hits.add(new Hit(h.node().title(), h.location(), h.excerpt(), () -> show(h.node()))));
                context.studies().search(text, 50).forEach(e -> {
                    Node topic;
                    try {
                        topic = context.workspace().find(e.topicId()).orElse(null);
                    } catch (java.sql.SQLException x) {
                        throw new IllegalStateException(x);
                    }
                    if (topic != null) hits.add(new Hit(e.question().lines().findFirst().orElse(""), (e.open() ? "Open question · " : "Answer · ") + topic.title(), "", () -> {
                        tree.refresh(topic.id());
                        openStudy(topic).show(e);
                    }));
                });
                context.knowledge().search(text, null, 30).forEach(p -> hits.add(new Hit(p.source(), "Your study folders",
                        p.text().substring(0, Math.min(160, p.text().length())).replaceAll("\\s+", " "), () -> openFile(p.file()))));
                return hits;
            }
        };
        task.setOnSucceeded(e -> showResults(text, task.getValue()));
        task.setOnFailed(e -> Dialogs.error("The search did not finish", task.getException()));
        status("Searching…");
        start("search", task);
    }

    private record Hit(String title, String location, String excerpt, Runnable open) { }

    private void showResults(String text, List<Hit> hits) {
        ListView<Hit> list = new ListView<>();
        list.getItems().setAll(hits);
        list.setPlaceholder(new Label("Nothing found for “" + text + "”"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Hit hit, boolean empty) {
                super.updateItem(hit, empty);
                setText(null);
                if (empty || hit == null) {
                    setGraphic(null);
                    return;
                }
                Label title = new Label(hit.title());
                title.getStyleClass().add("text-bold");
                VBox box = new VBox(2, title);
                String detail = hit.location() + (hit.excerpt().isEmpty() ? "" : (hit.location().isEmpty() ? "" : "  ·  ") + hit.excerpt());
                if (!detail.isEmpty()) {
                    Label small = new Label(detail);
                    small.getStyleClass().addAll("text-small", "text-muted");
                    box.getChildren().add(small);
                }
                setGraphic(box);
            }
        });
        Runnable open = () -> {
            Hit hit = list.getSelectionModel().getSelectedItem();
            if (hit != null) hit.open().run();
        };
        list.setOnMouseClicked(e -> open.run());
        list.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ENTER) open.run(); });
        Tab old = findTab("search");
        if (old != null) tabs.getTabs().remove(old);
        addTab("search", "Search: " + text, list);
        status(hits.size() == 1 ? "1 result" : hits.size() + " results");
    }
}
