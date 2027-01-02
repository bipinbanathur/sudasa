package com.base13.sudasa.app;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.nio.file.Path;
import javafx.concurrent.Task;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import com.base13.sudasa.core.MarkdownRenderer;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.PlanService;
import com.base13.sudasa.core.Workspace;
import com.base13.sudasa.core.library.FileKind;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.news.NewsService.Site;
import com.base13.sudasa.core.study.StudyService;

/** The left pane: every activity, sub-activity and document. */
final class NavigationTree {

    private record Place(Node node, String label) {
        @Override public String toString() { return label; }
    }

    private final MainWindow window;
    /** What is open, by id. It stays when the tree is built again, also for folders that are read later. */
    private final Set<Long> open = new HashSet<>();
    private long wanted = -1;
    private final TreeView<Node> view = new TreeView<>(new TreeItem<>());

    NavigationTree(MainWindow window) {
        this.window = window;
        view.setShowRoot(false);
        view.setId("navigation");
        view.setCellFactory(v -> new Cell());
        view.setOnKeyPressed(e -> {
            Node node = selected();
            if (node == null) return;
            if (e.getCode() == KeyCode.ENTER) activate(view.getSelectionModel().getSelectedItem());
            else if (node.isVirtual()) return;
            else if (e.getCode() == KeyCode.F2) rename(node);
            else if (e.getCode() == KeyCode.DELETE) delete(node);
            else return;
            e.consume();
        });
    }

    TreeView<Node> view() { return view; }

    Node selected() {
        TreeItem<Node> item = view.getSelectionModel().getSelectedItem();
        return item == null ? null : item.getValue();
    }

    /** Rebuilds from the database, keeping what was expanded and selected. */
    void refresh() {
        Node selected = selected();
        refresh(selected == null ? -1 : selected.id());
    }

    void refresh(long selectId) {
        Dialogs.attempt("The activities could not be loaded", () -> {
            boolean first = view.getRoot().getChildren().isEmpty();
            wanted = selectId;
            TreeItem<Node> root = new TreeItem<>();
            List<Node> nodes = workspace().all();
            if (first) nodes.stream().filter(n -> n.parentId() == null).forEach(n -> open.add(n.id()));
            Map<Long, List<Node>> inside = new HashMap<>();
            for (Node n : nodes) inside.computeIfAbsent(n.parentId() == null ? -1 : n.parentId(), k -> new ArrayList<>()).add(n);
            // Domains are listed directly in Learning.
            Node domains = nodes.stream().filter(n -> StudyService.DOMAINS.equals(n.view())).findFirst().orElse(null);
            if (domains != null && inside.containsKey(domains.parentId())) {
                List<Node> beside = inside.get(domains.parentId());
                int at = beside.indexOf(domains);
                beside.remove(at);
                beside.addAll(at, inside.getOrDefault(domains.id(), List.of()));
            }
            Map<Long, List<Site>> sites = window.context().news().sites().stream().collect(java.util.stream.Collectors.groupingBy(Site::topicId));
            for (Node n : inside.getOrDefault(-1L, List.of())) root.getChildren().add(stored(n, inside, sites));
            view.setRoot(root);
            TreeItem<Node> target = find(root, selectId);
            if (target != null) {
                for (TreeItem<Node> p = target.getParent(); p != null; p = p.getParent()) p.setExpanded(true);
                view.getSelectionModel().select(target);
            }
        });
    }

    private static TreeItem<Node> find(TreeItem<Node> from, long id) {
        if (from.getValue() != null && from.getValue().id() == id) return from;
        for (TreeItem<Node> c : from.getChildren()) {
            TreeItem<Node> found = find(c, id);
            if (found != null) return found;
        }
        return null;
    }

    private TreeItem<Node> item(Node n) { return remember(new TreeItem<>(n, Icons.of(n))); }

    private TreeItem<Node> remember(TreeItem<Node> item) {
        long id = item.getValue().id();
        item.setExpanded(open.contains(id));
        item.expandedProperty().addListener((o, was, is) -> { if (is) open.add(id); else open.remove(id); });
        return item;
    }

    /** A stored entry, with what belongs in it that is kept elsewhere: websites, projects, and folders on the computer. */
    private TreeItem<Node> stored(Node n, Map<Long, List<Node>> inside, Map<Long, List<Site>> sites) throws Exception {
        List<TreeItem<Node>> children = new ArrayList<>();
        List<Node> own = inside.getOrDefault(n.id(), List.of());
        if (PlansPage.ALL.equals(n.view())) {
            addProjects(n, children);
        }
        for (Node c : own) if (!elsewhere(n, c, inside)) children.add(stored(c, inside, sites));
        if (NewsService.TOPIC.equals(n.view())) {
            for (Site s : sites.getOrDefault(n.id(), List.of())) children.add(item(Node.virtual(n, Node.Kind.DOCUMENT, s.title(), "site:" + s.id())));
        }
        if ("reference.all".equals(n.view())) {
            for (var c : window.context().reference().categories()) {
                children.add(remember(new FolderItem(Node.virtual(n, Node.Kind.FOLDER, c.name(), "reference:" + c.id()), c.folder(), List.of())));
            }
        }
        List<Path> linked = StudyService.TOPIC.equals(n.view()) && n.kind() == Node.Kind.FOLDER ? window.context().studies().folders(n) : List.of();
        if (linked.size() == 1) return remember(new FolderItem(n, linked.getFirst(), children));
        for (Path p : linked) children.add(remember(new FolderItem(Node.virtual(n, Node.Kind.FOLDER, name(p), "folder:" + p), p, List.of())));
        TreeItem<Node> item = item(n);
        item.getChildren().setAll(children);
        return item;
    }

    /** True for what has a place on a page, so that the tree doesn't list it too: plans by date, and the notes and questions of projects and domains. */
    private boolean elsewhere(Node in, Node n, Map<Long, List<Node>> inside) throws Exception {
        if (StudyService.TOPIC.equals(in.view())) return n.isDocument() || "studies.questions".equals(n.view()) || in.parentId() == null && n.view() == null && n.title().equals("Research Notes");
        if (!PlansPage.ALL.equals(in.view())) return false;
        if (isPeriod(n)) return true;
        if (n.isDocument() || !n.title().equals(PlanDetail.NOTES)) return false;
        Set<Long> used = new HashSet<>();
        window.context().plans().load().all().forEach(i -> { if (i.notesNode() != null) used.add(i.notesNode()); });
        // Notes whose project or task was deleted, and documents the user put there, stay in reach.
        return inside.getOrDefault(n.id(), List.of()).stream().allMatch(d -> used.contains(d.id()));
    }

    private static boolean isPeriod(Node n) { return n.view() != null && n.view().matches("plans\\.(day|week|month|year)"); }

    private static String name(Path p) { return p.getFileName() == null ? p.toString() : p.getFileName().toString(); }

    /** The dashboard, the tasks without a project, then the projects in their categories. */
    private void addProjects(Node top, List<TreeItem<Node>> into) throws Exception {
        PlanService plans = window.context().plans();
        List<PlanItem> projects = plans.load().projects().stream().sorted(java.util.Comparator.comparing(p -> !p.status().open())).toList();
        into.add(item(Node.virtual(top, Node.Kind.FOLDER, "Dashboard", "projects.dashboard")));
        into.add(item(Node.virtual(top, Node.Kind.FOLDER, "Tasks", PlansPage.TASKS)));
        Map<Long, TreeItem<Node>> categories = new HashMap<>();
        List<PlanService.Category> all = plans.categories();
        for (PlanService.Category c : all) {
            TreeItem<Node> item = item(Node.virtual(top, Node.Kind.FOLDER, c.name(), "projects.category:" + c.id()));
            categories.put(c.id(), item);
            if (c.parentId() == null) into.add(item);
            else categories.get(c.parentId()).getChildren().add(item);
        }
        TreeItem<Node> none = item(Node.virtual(top, Node.Kind.FOLDER, "No category", "projects.category:" + DashboardPage.NO_CATEGORY));
        for (PlanItem p : projects) {
            categories.getOrDefault(p.categoryId() == null ? -1L : p.categoryId(), none).getChildren().add(item(Node.virtual(top, Node.Kind.DOCUMENT, p.title(), "project:" + p.id())));
        }
        if (!none.getChildren().isEmpty()) into.add(none);
    }

    /** Opens and shows an entry that is not stored, such as a category of Reference. */
    void expand(String view) {
        TreeItem<Node> item = findView(this.view.getRoot(), view);
        if (item == null) return;
        for (TreeItem<Node> p = item; p != null; p = p.getParent()) p.setExpanded(true);
        this.view.getSelectionModel().select(item);
        this.view.scrollTo(Math.max(0, this.view.getRow(item) - 3));
    }

    TreeItem<Node> findView(TreeItem<Node> from, String view) {
        if (from.getValue() != null && view.equals(from.getValue().view())) return from;
        for (TreeItem<Node> c : from.getChildren()) {
            TreeItem<Node> found = findView(c, view);
            if (found != null) return found;
        }
        return null;
    }

    /** An entry that also holds a folder on the computer. The folder is read each time the entry is opened, so new files appear. */
    private final class FolderItem extends TreeItem<Node> {
        private final Path folder;
        private final List<TreeItem<Node>> first;
        private boolean empty;

        FolderItem(Node node, Path folder, List<TreeItem<Node>> first) {
            super(node, Icons.of(node));
            this.folder = folder;
            this.first = first;
            getChildren().setAll(first);
            expandedProperty().addListener((o, was, is) -> { if (is) read(); });
        }

        @Override public boolean isLeaf() { return empty && first.isEmpty(); }

        private void read() {
            Task<List<FileKind.Entry>> task = new Task<>() {
                @Override protected List<FileKind.Entry> call() throws Exception { return FileKind.list(folder); }
            };
            task.setOnSucceeded(e -> {
                List<TreeItem<Node>> all = new ArrayList<>(first);
                for (FileKind.Entry f : task.getValue()) {
                    // Files that are still there keep their entry, so that what is open inside them stays.
                    String key = (f.folder() ? "folder:" : "file:") + f.path();
                    TreeItem<Node> known = getChildren().stream().filter(c -> key.equals(c.getValue().view())).findFirst().orElse(null);
                    Node node = Node.virtual(getValue(), f.folder() ? Node.Kind.FOLDER : Node.Kind.DOCUMENT, name(f.path()), key);
                    all.add(known != null ? known : f.folder() ? remember(new FolderItem(node, f.path(), List.of())) : item(node));
                }
                empty = all.isEmpty();
                if (!all.equals(getChildren())) getChildren().setAll(all);
                if (empty) window.status("No PDF, Markdown or HTML files in " + folder);
                for (TreeItem<Node> c : all) if (c.getValue().id() == wanted) view.getSelectionModel().select(c);
            });
            task.setOnFailed(e -> {
                setExpanded(false);
                window.status("This folder could not be opened: " + folder);
            });
            window.start("tree-folder", task);
        }
    }

    private Workspace workspace() { return window.context().workspace(); }

    void newActivity() {
        Dialogs.ask("Name of the new activity", "").ifPresent(name -> Dialogs.attempt("The activity was not added",
                () -> window.show(workspace().createActivity(name))));
    }

    void newFolder(Node parent) {
        Dialogs.ask("New sub-activity in " + parent.title(), "").ifPresent(name -> Dialogs.attempt("The sub-activity was not added",
                () -> window.show(workspace().createFolder(parent, name))));
    }

    /** Creates a document in the selected folder, or beside the selected document. */
    void newDocument() {
        Node node = selected();
        if (node == null) {
            Dialogs.info("Choose where the document goes", "Select an activity or sub-activity on the left, then try again.");
            return;
        }
        Dialogs.attempt("The document was not added", () -> {
            Node parent = node.isDocument() || node.isVirtual() ? workspace().find(node.parentId()).orElseThrow() : node;
            newDocument(parent);
        });
    }

    void newDocument(Node parent) {
        Dialogs.ask("New document in " + parent.title(), "").ifPresent(name -> Dialogs.attempt("The document was not added", () -> {
            Node doc = workspace().createDocument(parent, name);
            refresh(doc.id());
            window.openDocument(doc);
        }));
    }

    private void rename(Node node) {
        Dialogs.ask("Rename " + node.title(), node.title()).ifPresent(name -> Dialogs.attempt("The item was not renamed", () -> {
            workspace().rename(node, name);
            refresh(node.id());
            window.titlesChanged();
        }));
    }

    private void delete(Node node) {
        String what = node.isDocument() ? "You can bring it back from Settings, under Deleted items."
                : "Everything inside it goes too. You can bring it back from Settings, under Deleted items.";
        if (!Dialogs.confirm("Delete " + node.title() + "?", what, "Delete")) return;
        Dialogs.attempt("The item was not deleted", () -> {
            if (!window.saveAll()) return;
            workspace().delete(node);
            refresh();
            window.closeMissing();
        });
    }

    void move(Node node) {
        Dialogs.attempt("The item was not moved", () -> {
            List<Place> places = new ArrayList<>();
            for (Node n : workspace().all()) {
                if (n.isDocument() || n.id() == node.id()) continue;
                String path = workspace().location(n);
                places.add(new Place(n, path.isEmpty() ? n.title() : path + " › " + n.title()));
            }
            places.sort((a, b) -> a.label().compareToIgnoreCase(b.label()));
            Place current = places.stream().filter(p -> node.parentId().equals(p.node().id())).findFirst().orElse(null);
            ChoiceDialog<Place> dialog = new ChoiceDialog<>(current, places);
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("Move " + node.title() + " to");
            dialog.setGraphic(null);
            var chosen = dialog.showAndWait();
            if (chosen.isPresent() && chosen.get() != current) {
                workspace().move(node, chosen.get().node());
                refresh(node.id());
            }
        });
    }

    private void reorder(Node node, int offset) {
        Dialogs.attempt("The item was not moved", () -> {
            workspace().reorder(node, offset);
            refresh(node.id());
        });
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    /** Folders open and close in the tree. Everything else is shown on the right. */
    private void activate(TreeItem<Node> item) {
        String v = item.getValue().view();
        if (v != null && (v.startsWith("folder:") || v.startsWith("reference:"))) item.setExpanded(!item.isExpanded());
        else window.open(item.getValue());
    }

    private static String rest(Node node) { return node.view().substring(node.view().indexOf(':') + 1); }

    private ContextMenu virtualMenu(Node node) {
        ContextMenu menu = new ContextMenu();
        String v = node.view();
        if (v.startsWith("folder:") || v.startsWith("reference:") || v.startsWith("file:")) {
            if (v.startsWith("file:")) menu.getItems().addAll(item("Open", () -> window.open(node)), item("Open in its own program", () -> window.openFile(Path.of(rest(node)))));
            if (v.startsWith("folder:")) menu.getItems().add(item("Show the folder in Windows", () -> window.openFile(Path.of(rest(node)))));
            if (v.startsWith("reference:")) menu.getItems().add(item("Change the category or folder…", () -> window.openSettings().select("Reference")));
            return menu;
        }
        menu.getItems().add(item("Open", () -> window.open(node)));
        if (v.startsWith("site:")) {
            menu.getItems().addAll(item("Open in my browser", () -> window.site(node).ifPresent(s -> window.openLink(s.url()))), item("Change websites…", () -> window.openSettings().select("News")));
        } else if (v.startsWith("project:")) {
            menu.getItems().add(item("Delete…", () -> Dialogs.attempt("The project was not deleted", () -> {
                var project = window.context().plans().find(Long.parseLong(rest(node)));
                if (project.isEmpty() || !Dialogs.confirm("Delete " + node.title() + "?", "Its goals and tasks go too. You can bring it back from Settings, under Deleted items.", "Delete")) return;
                window.context().plans().delete(project.get());
                window.projectDeleted(project.get().id());
            })));
        } else if (v.startsWith("projects.")) {
            Long category = v.startsWith("projects.category:") ? Long.valueOf(rest(node)) : null;
            menu.getItems().addAll(item("New project…", () -> DashboardPage.newProject(window, category)), item("Change categories and types…", () -> window.openSettings().select("Projects")));
        }
        return menu;
    }

    private ContextMenu menu(Node node) {
        if (node.isVirtual()) return virtualMenu(node);
        ContextMenu menu = new ContextMenu();
        if (NewsService.TOPIC.equals(node.view())) {
            menu.getItems().addAll(item("Open all its websites", () -> window.openSites(node)), item("Add or change websites…", () -> window.openSettings().select("News")));
        }
        if (!node.isDocument()) menu.getItems().add(item("Open", () -> window.open(node)));
        if (node.isDocument()) {
            menu.getItems().addAll(item("Open", () -> window.openDocument(node)), item("Copy link", () -> {
                ClipboardContent content = new ClipboardContent();
                content.putString("[" + node.title().replaceAll("([\\[\\]\\\\])", "\\\\$1") + "](" + MarkdownRenderer.LINK_SCHEME + ":" + node.id() + ")");
                Clipboard.getSystemClipboard().setContent(content);
                window.status("Link copied. Paste it into any document.");
            }), item("Make a post from it…", () -> Dialogs.attempt("The post was not made", () -> {
                if (window.saveAll()) window.makePost(node.title(), workspace().documents().read(node.file()),
                        "- [" + node.title().replaceAll("([\\[\\]\\\\])", "\\\\$1") + "](" + MarkdownRenderer.LINK_SCHEME + ":" + node.id() + ")");
            })));
        } else {
            menu.getItems().addAll(item("New document…", () -> newDocument(node)));
            menu.getItems().addAll(additions(node));
        }
        menu.getItems().addAll(new SeparatorMenuItem(), item("Rename…", () -> rename(node)));
        if (node.kind() != Node.Kind.ACTIVITY) menu.getItems().add(item("Move to…", () -> move(node)));
        menu.getItems().addAll(item("Move up", () -> reorder(node, -1)), item("Move down", () -> reorder(node, 1)),
                new SeparatorMenuItem(), item("Delete…", () -> delete(node)));
        return menu;
    }

    /** What can be added in this place, in the words that fit it. */
    private List<MenuItem> additions(Node node) {
        if (PlansPage.ALL.equals(node.view())) {
            return List.of(item("New project…", () -> DashboardPage.newProject(window, null)), item("New sub-activity…", () -> newFolder(node)));
        }
        if (StudyService.TOPIC.equals(node.view())) return List.of(item("Change domains and folders…", () -> window.openSettings().select("Learning")));
        if ("reference.all".equals(node.view())) return List.of(item("Choose categories and folders…", () -> window.openSettings().select("Reference")));
        if (NewsService.ALL.equals(node.view())) {
            return List.of(item("New category…", () -> window.news().follow(false)));
        }
        return List.of(item("New sub-activity…", () -> newFolder(node)));
    }

    private final class Cell extends TreeCell<Node> {
        Cell() {
            setOnMouseClicked(e -> {
                if (isEmpty() || e.getButton() != MouseButton.PRIMARY || e.getTarget() instanceof javafx.scene.Node n && inArrow(n)) return;
                activate(getTreeItem());
            });
        }

        /** The arrow only expands and collapses; it doesn't open the item. */
        private boolean inArrow(javafx.scene.Node target) {
            for (javafx.scene.Node n = target; n != null && n != this; n = n.getParent()) if (n == getDisclosureNode()) return true;
            return false;
        }

        @Override protected void updateItem(Node node, boolean empty) {
            super.updateItem(node, empty);
            setText(empty || node == null ? null : node.title());
            setGraphic(empty || node == null ? null : getTreeItem().getGraphic());
            setContextMenu(empty || node == null ? null : menu(node));
        }
    }
}
