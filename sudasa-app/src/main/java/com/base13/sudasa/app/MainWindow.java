package com.base13.sudasa.app;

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
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Hyperlink;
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
import com.base13.sudasa.core.AppContext;
import com.base13.sudasa.core.MarkdownRenderer;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.Settings.Theme;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.posts.PostType;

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
    private final NewsUpdates news = new NewsUpdates(this);
    private final AiWork ai = new AiWork(this);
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
        tabs.getTabs().addListener((javafx.collections.ListChangeListener<Tab>) c -> {
            while (c.next()) for (Tab t : c.getRemoved()) if (page(t) != null && !tabs.getTabs().contains(t)) page(t).closed();
        });
        SplitPane split = new SplitPane(tree.view(), tabs);
        split.setDividerPositions(0.22);
        SplitPane.setResizableWithParent(tree.view(), false);

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label reading = new Label();
        reading.textProperty().bind(knowledge.status());
        reading.visibleProperty().bind(knowledge.running());
        Label collecting = new Label();
        collecting.textProperty().bind(news.status());
        collecting.visibleProperty().bind(news.running());
        collecting.managedProperty().bind(news.running());
        Hyperlink stop = new Hyperlink("Stop writing");
        stop.setOnAction(e -> ai.stop());
        stop.visibleProperty().bind(ai.running());
        stop.managedProperty().bind(ai.running());
        HBox footer = new HBox(12, status, stop, gap, collecting, reading, path);
        footer.getStyleClass().add("status-bar");
        footer.setPadding(new Insets(5, 12, 5, 12));
        root.setTop(bar);
        root.setCenter(split);
        root.setBottom(footer);
        tree.refresh();
        openHome();
        knowledge.start();
        news.begin();
    }

    BorderPane root() { return root; }
    AppContext context() { return context; }
    NavigationTree tree() { return tree; }
    TabPane tabs() { return tabs; }
    KnowledgeUpdates knowledge() { return knowledge; }
    NewsUpdates news() { return news; }
    AiWork ai() { return ai; }

    void newsChanged() {
        Tab settings = findTab("settings");
        if (settings != null) ((SettingsPage) settings.getContent().getProperties().get(SettingsPage.class)).newsChanged();
        Tab tab = tabs.getSelectionModel().getSelectedItem();
        if (page(tab) instanceof NewsPage p) p.refresh();
        else if (tab != null && "home".equals(tab.getUserData())) home.refresh();
    }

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
        news.end();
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
        choose(tab);
        return tab;
    }

    /** Shows a tab. If the user wants only one, the others are saved and closed; one that can't be saved stays open. */
    private void choose(Tab tab) {
        tabs.getSelectionModel().select(tab);
        Dialogs.attempt("The other tabs could not be closed", () -> {
            if (context.settings().oneTab()) tabs.getTabs().removeIf(t -> t != tab && saved(t));
        });
    }

    private static boolean saved(Tab tab) {
        if (page(tab) != null) return page(tab).save();
        return editor(tab) == null || editor(tab).save();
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
        if ("settings".equals(tab.getUserData())) ((SettingsPage) tab.getContent().getProperties().get(SettingsPage.class)).newsChanged();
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
        else choose(tab);
    }

    SettingsPage openSettings() {
        Tab tab = findTab("settings");
        if (tab != null) {
            choose(tab);
            return (SettingsPage) tab.getContent().getProperties().get(SettingsPage.class);
        }
        SettingsPage page = new SettingsPage(this);
        page.root().getProperties().put(SettingsPage.class, page);
        addTab("settings", "Settings", page.root());
        return page;
    }

    /** Opens what the tree item stands for: a document, a built-in page or a list of what is inside. */
    void open(Node node) {
        if (node.isVirtual()) openVirtual(node);
        else if (node.isDocument()) openDocument(node);
        else if (node.view() == null) openFolder(node);
        else if (node.view().equals(PlansPage.ALL)) openDashboard(null).projects();
        else if (node.view().equals("reference.all")) openPage("reference.all", "Reference", () -> new ReferencePage(this), ReferencePage::root);
        else if (node.view().equals(com.base13.sudasa.core.study.StudyService.DOMAINS)) openSettings().select("Learning");
        else if (node.view().equals("studies.topic")) openStudy(node);
        else if (node.view().equals("studies.questions")) openLearning().view(false);
        else if (node.view().equals(NewsService.BRIEFS)) openBrief();
        else if (node.view().startsWith("news.")) openNews(node);
        else if (node.view().startsWith("social.")) openPosts(node);
        else openPlans(node.view());
    }

    /** Opens a website, a project, a list of projects or one of the user's own files. */
    private void openVirtual(Node node) {
        String view = node.view();
        String rest = view.substring(view.indexOf(':') + 1);
        if (view.startsWith("site:")) site(node).ifPresent(s -> openSites(List.of(s)));
        else if (view.startsWith("file:")) openPath(java.nio.file.Path.of(rest));
        else if (view.startsWith("project:")) openProject(Long.parseLong(rest));
        else if (view.startsWith("projects.category:")) openDashboard(Long.valueOf(rest));
        else if (view.equals("projects.dashboard")) openDashboard(null).projects();
        else if (view.equals(PlansPage.TASKS)) openPlans(PlansPage.TASKS);
    }

    /** Shows the tab with this key, or makes it. */
    private <P extends Page> P openPage(String key, String title, java.util.function.Supplier<P> make, java.util.function.Function<P, ? extends javafx.scene.Node> root) {
        Tab tab = findTab(key);
        if (tab != null) {
            choose(tab);
            @SuppressWarnings("unchecked") P page = (P) page(tab);
            return page;
        }
        P page = make.get();
        root.apply(page).getProperties().put(Page.class, page);
        Dialogs.attempt("The appearance could not be applied", () -> page.style(context.settings().theme() == Theme.DARK, context.settings().fontSize()));
        addTab(key, title, root.apply(page));
        return page;
    }

    java.util.Optional<NewsService.Site> site(Node node) {
        try {
            return context.news().sites().stream().filter(s -> node.view().equals("site:" + s.id())).findFirst();
        } catch (java.sql.SQLException e) {
            Dialogs.error("The website could not be found", e);
            return java.util.Optional.empty();
        }
    }

    private BrowserPage browserPage() { return openPage("news.browser", "News websites", () -> new BrowserPage(this), BrowserPage::root); }

    BrowserPage openSites(List<NewsService.Site> sites) {
        BrowserPage page = browserPage();
        Dialogs.attempt("The website could not be opened", () -> page.open(sites, sites.size() == 1 && context.settings().oneTab()));
        return page;
    }

    /** Opens every website of a news category, each in its own tab of the browser. */
    void openSites(Node category) {
        Dialogs.attempt("The websites could not be opened", () -> {
            List<NewsService.Site> sites = context.news().sites().stream().filter(s -> s.topicId() == category.id()).toList();
            if (sites.isEmpty()) status("No websites in " + category.title() + " yet. Add them in Settings, under News.");
            else openSites(sites);
        });
    }

    DashboardPage openDashboard(Long category) {
        return openPage("projects.category:" + category, category == null ? "Dashboard" : "Projects", () -> new DashboardPage(this, category), DashboardPage::root);
    }

    ProjectPage openProject(long id) { return openPage("project:" + id, "Project", () -> new ProjectPage(this, id), ProjectPage::root); }

    void tabTitle(Page page, String title) { tabs.getTabs().stream().filter(t -> page(t) == page).forEach(t -> t.setText(title)); }

    void projectDeleted(long id) {
        tree.refresh();
        Tab tab = findTab("project:" + id);
        if (tab != null) tabs.getTabs().remove(tab);
        if (tabs.getTabs().isEmpty()) openDashboard(null);
        tabChanged(tabs.getSelectionModel().getSelectedItem());
    }

    /** Opens a file inside SuDasa if it can show that kind, otherwise in the program Windows uses for it. */
    void openPath(java.nio.file.Path file) {
        if (com.base13.sudasa.core.library.FileKind.of(file) == null) openFile(file);
        else openPage("file:" + file, file.getFileName().toString(), () -> new FilePage(this, file), FilePage::root);
    }

    /** Shows a document on the page of its domain, where it can be explained. */
    void study(Node topic, java.nio.file.Path file) {
        StudyPage page = openStudy(topic);
        page.view(true);
        page.reader().show(file);
    }

    private record FolderKey(long node) { }

    private void openFolder(Node node) {
        FolderKey key = new FolderKey(node.id());
        Tab tab = findTab(key);
        if (tab != null) {
            choose(tab);
            return;
        }
        FolderPage page = new FolderPage(this, node);
        page.root().getProperties().put(Page.class, page);
        addTab(key, node.title(), page.root());
    }

    /** The tasks without a project have a page of their own. What is planned for a time is on the dashboard. */
    PlansPage openPlans(String view) {
        if (!view.equals(PlansPage.TASKS)) return openDashboard(null).plans(view);
        Tab tab = findTab(view);
        if (tab != null) {
            choose(tab);
            return (PlansPage) page(tab);
        }
        PlansPage page = new PlansPage(this, view);
        page.root().getProperties().put(Page.class, page);
        addTab(view, page.title(), page.root());
        return page;
    }

    private record NewsKey(long node) { }

    NewsPage openNews(Node node) {
        NewsKey key = new NewsKey(node.id());
        Tab tab = findTab(key);
        if (tab != null) {
            choose(tab);
            return (NewsPage) page(tab);
        }
        NewsPage page = new NewsPage(this, node);
        page.root().getProperties().put(Page.class, page);
        Dialogs.attempt("The appearance could not be applied",
                () -> page.style(context.settings().theme() == Theme.DARK, context.settings().fontSize()));
        addTab(key, node.title(), page.root());
        return page;
    }

    /** Today's brief, or the latest one, or the news itself if there is none yet. */
    private void openBrief() {
        Dialogs.attempt("The brief could not be opened", () -> {
            List<Node> nodes = context.workspace().all();
            Node folder = nodes.stream().filter(n -> NewsService.BRIEFS.equals(n.view())).findFirst().orElseThrow();
            var latest = nodes.stream().filter(n -> n.isDocument() && n.parentId() == folder.id()).max(java.util.Comparator.comparing(Node::createdAt).thenComparing(Node::id));
            if (latest.isPresent()) openDocument(latest.get());
            else nodes.stream().filter(n -> NewsService.ALL.equals(n.view())).findFirst().ifPresent(this::openNews);
        });
    }

    private void openPosts(Node node) {
        Tab tab = findTab(node.view());
        if (tab != null) {
            choose(tab);
            return;
        }
        PostsPage page = new PostsPage(this, node);
        page.root().getProperties().put(Page.class, page);
        addTab(node.view(), page.title(), page.root());
    }

    /** Asks for a platform, then starts a post from the given material. */
    void makePost(String title, String material, String sources) {
        ChoiceDialog<PostType> dialog = new ChoiceDialog<>(PostType.LINKEDIN_POST, PostType.values());
        dialog.setTitle("SuDasa");
        dialog.setHeaderText("What do you want to make?");
        dialog.setGraphic(null);
        dialog.showAndWait().ifPresent(type -> newPost(type, title, material, sources));
    }

    void newPost(PostType type, String title, String material, String sources) {
        String start = title.length() > 120 ? title.substring(0, 120) : title;
        Dialogs.ask("Title of the new " + type.platform().label() + " " + type.label().toLowerCase(java.util.Locale.ROOT), start).ifPresent(name ->
                Dialogs.attempt("The post was not made", () -> {
                    show(context.posts().create(type, name, material, sources));
                    status(material.isBlank() ? "Write over the hints, or choose Write with AI" : "The material is kept with this post. See it under More.");
                }));
    }

    private record StudyKey(long topic) { }

    StudyPage openStudy(Node topic) {
        StudyKey key = new StudyKey(topic.id());
        Tab tab = findTab(key);
        if (tab != null) {
            choose(tab);
            return (StudyPage) page(tab);
        }
        StudyPage page = new StudyPage(this, topic);
        page.root().getProperties().put(Page.class, page);
        Dialogs.attempt("The appearance could not be applied",
                () -> page.style(context.settings().theme() == Theme.DARK, context.settings().fontSize()));
        addTab(key, topic.title(), page.root());
        return page;
    }

    /** Opens one of the user's own files in the program Windows uses for it. */
    void openFile(java.nio.file.Path file) { browser.accept(file.toUri().toString()); }

    private Stream<Page> pages() { return tabs.getTabs().stream().map(MainWindow::page).filter(java.util.Objects::nonNull); }

    /** Shows an item where it belongs: in its project, or among the tasks without one. */
    void openPlan(PlanItem item) {
        Dialogs.attempt("The item could not be opened", () -> {
            PlanItem now = context.plans().load().get(item.id());
            PlanItem project = now == null ? null : context.plans().load().project(now);
            if (now == null) status("That item was deleted");
            else if (project == null) openPlans(PlansPage.TASKS).reveal(now.id());
            else if (project.id() == now.id()) openProject(now.id());
            else openProject(project.id()).reveal(now);
        });
    }

    private static Page page(Tab tab) {
        return tab != null && tab.getContent() != null
                && tab.getContent().getProperties().get(Page.class) instanceof Page p ? p : null;
    }

    /** The questions and notes of all domains. */
    private StudyPage openLearning() {
        try {
            return openStudy(context.workspace().all().stream().filter(n -> n.parentId() == null && "studies.topic".equals(n.view())).findFirst().orElseThrow());
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Notes open on the page of their project or domain. */
    private boolean openNote(Node node) throws Exception {
        var all = context.plans().load();
        for (PlanItem i : all.all()) {
            if (i.notesNode() == null || i.notesNode() != node.id() || all.project(i) == null) continue;
            openProject(all.project(i).id()).showNotes(node);
            return true;
        }
        Node topic = context.studies().topicOf(node);
        if (topic == null) return false;
        openStudy(topic).showNote(node);
        return true;
    }

    void openDocument(Node node) {
        boolean[] shown = new boolean[1];
        if (!Dialogs.attempt("The note could not be opened", () -> shown[0] = openNote(node)) || shown[0]) return;
        Tab open = findTab(node.id());
        if (open != null) {
            choose(open);
            return;
        }
        Dialogs.attempt("The document could not be opened", () -> {
            var file = context.workspace().documents().resolve(node.file());
            if (!java.nio.file.Files.exists(file)) {
                throw new java.io.IOException("Its file is missing: " + file);
            }
            MarkdownEditor editor = openEditor(node.id(), node.title(), file, () -> Dialogs.attempt("The change time was not recorded",
                    () -> context.workspace().touch(node)));
            var post = context.posts().find(node);
            if (post.isPresent()) {
                PostBar bar = new PostBar(this, node, post.get(), editor);
                editor.root().setTop(new VBox(bar.root(), editor.root().getTop()));
                editor.root().getProperties().put(PostBar.class, bar);
            } else if (isBrief(node)) {
                editor.root().setTop(new VBox(briefBar(editor), editor.root().getTop()));
            }
        });
    }

    void openInstruction(com.base13.sudasa.core.InstructionFiles.Entry entry) {
        Tab open = findTab(entry.file());
        if (open != null) choose(open);
        else Dialogs.attempt("The file could not be opened", () -> openEditor(entry.file(), entry.label(), entry.file(), () -> { }));
    }

    private boolean isBrief(Node node) throws Exception {
        return node.parentId() != null && context.workspace().find(node.parentId()).filter(p -> NewsService.BRIEFS.equals(p.view())).isPresent();
    }

    /** A brief can get a short AI summary at the top. */
    private javafx.scene.Node briefBar(MarkdownEditor editor) {
        java.util.concurrent.Callable<com.base13.sudasa.core.ai.AiRequest> request = () -> context.news().summarise(editor.source().getText(), context.settings().aiChoice());
        java.util.function.BiConsumer<String, String> done = (text, by) -> {
            editor.source().setText(NewsService.withSummary(editor.source().getText(), text, by));
            editor.save();
        };
        Button ask = button("Add a short summary…", "Uses the AI you chose in Settings", () -> ai.ask("This brief", request, done));
        ask.disableProperty().bind(ai.running());
        HBox bar = new HBox(8, ask, new javafx.scene.control.MenuButton("Use my own chat", null, menuItem("Copy the brief for Claude or ChatGPT", () -> ai.copy(request)),
                menuItem("Paste the answer", () -> ai.paste(request, done))));
        bar.setPadding(new Insets(10, 16, 10, 16));
        return bar;
    }

    private static javafx.scene.control.MenuItem menuItem(String text, Runnable action) {
        var item = new javafx.scene.control.MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    private MarkdownEditor openEditor(Object key, String title, java.nio.file.Path file, Runnable afterSave) throws Exception {
        MarkdownEditor editor = new MarkdownEditor(file, context.settings().viewMode(), new MarkdownEditor.Host() {
            @Override public void status(String message) { MainWindow.this.status(message); }
            @Override public void openLink(String link) { MainWindow.this.openLink(link); }
            @Override public void saved() { afterSave.run(); }
        });
        editor.root().getProperties().put(MarkdownEditor.class, editor);
        editor.style(context.settings().theme() == Theme.DARK, context.settings().fontSize());
        addTab(key, title, editor.root());
        status("Ready");
        return editor;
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
        if (tab.getUserData() instanceof NewsKey key) return key.node();
        if (tab.getUserData() instanceof FolderKey key) return key.node();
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
                else if (page(tab) instanceof FolderPage p) p.refresh();
            }
            if (tabs.getTabs().isEmpty()) openHome();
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
        news.begin();
    }

    void runSearch(String text) {
        if (text.isBlank()) return;
        saveAll();
        Task<List<Hit>> task = new Task<>() {
            @Override protected List<Hit> call() throws Exception {
                List<Hit> hits = new ArrayList<>();
                context.plans().search(text, 100).forEach(h -> hits.add(new Hit(h.item().title(),
                        "Projects · " + h.item().type() + " · " + h.item().status(), h.excerpt(), () -> openPlan(h.item()))));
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
                context.news().search(text, 30).forEach(s -> hits.add(new Hit(s.lead().title(), "News · " + String.join(", ", s.publishers()), "", () -> openStory(s))));
                context.knowledge().search(text, List.of(), 30).forEach(p -> hits.add(new Hit(p.source(), "Your folders",
                        p.text().substring(0, Math.min(160, p.text().length())).replaceAll("\\s+", " "), () -> openPath(p.file()))));
                return hits;
            }
        };
        task.setOnSucceeded(e -> showResults(text, task.getValue()));
        task.setOnFailed(e -> Dialogs.error("The search did not finish", task.getException()));
        status("Searching…");
        start("search", task);
    }

    void openStory(NewsService.Story story) {
        Dialogs.attempt("The story could not be opened", () -> {
            Node all = context.workspace().all().stream().filter(n -> NewsService.ALL.equals(n.view())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("The News activity was deleted. Restore it from Settings, under Deleted items."));
            openNews(all).show(story);
        });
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
