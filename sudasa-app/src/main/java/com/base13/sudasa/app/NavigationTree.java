package com.base13.sudasa.app;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import com.base13.sudasa.core.Workspace;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.study.StudyService;

/** The left pane: every activity, sub-activity and document. */
final class NavigationTree {

    private record Place(Node node, String label) {
        @Override public String toString() { return label; }
    }

    private final MainWindow window;
    private final TreeView<Node> view = new TreeView<>(new TreeItem<>());

    NavigationTree(MainWindow window) {
        this.window = window;
        view.setShowRoot(false);
        view.setId("navigation");
        view.setCellFactory(v -> new Cell());
        view.setOnKeyPressed(e -> {
            Node node = selected();
            if (node == null) return;
            if (e.getCode() == KeyCode.ENTER && (node.isDocument() || node.view() != null)) window.open(node);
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
            Set<Long> expanded = new HashSet<>();
            collectExpanded(view.getRoot(), expanded);
            boolean first = view.getRoot().getChildren().isEmpty();
            TreeItem<Node> root = new TreeItem<>();
            List<Node> nodes = workspace().all();
            Map<Long, TreeItem<Node>> items = new HashMap<>();
            for (Node n : nodes) items.put(n.id(), new TreeItem<>(n, Icons.of(n.kind())));
            for (Node n : nodes) {
                TreeItem<Node> item = items.get(n.id());
                item.setExpanded(expanded.contains(n.id()) || first && n.parentId() == null);
                TreeItem<Node> parent = n.parentId() == null ? root : items.get(n.parentId());
                if (parent != null) parent.getChildren().add(item);
            }
            view.setRoot(root);
            TreeItem<Node> target = items.get(selectId);
            if (target != null) {
                for (TreeItem<Node> p = target.getParent(); p != null; p = p.getParent()) p.setExpanded(true);
                view.getSelectionModel().select(target);
            }
        });
    }

    private static void collectExpanded(TreeItem<Node> item, Set<Long> into) {
        if (item.getValue() != null && item.isExpanded()) into.add(item.getValue().id());
        item.getChildren().forEach(c -> collectExpanded(c, into));
    }

    private Workspace workspace() { return window.context().workspace(); }

    void newActivity() {
        Dialogs.ask("Name of the new activity", "").ifPresent(name -> Dialogs.attempt("The activity was not added",
                () -> refresh(workspace().createActivity(name).id())));
    }

    void newFolder(Node parent) {
        Dialogs.ask("New sub-activity in " + parent.title(), "").ifPresent(name -> Dialogs.attempt("The sub-activity was not added",
                () -> refresh(workspace().createFolder(parent, name).id())));
    }

    /** Creates a document in the selected folder, or beside the selected document. */
    void newDocument() {
        Node node = selected();
        if (node == null) {
            Dialogs.info("Choose where the document goes", "Select an activity or sub-activity on the left, then try again.");
            return;
        }
        Dialogs.attempt("The document was not added", () -> {
            Node parent = node.isDocument() ? workspace().find(node.parentId()).orElseThrow() : node;
            newDocument(parent);
        });
    }

    private void newDocument(Node parent) {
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

    private void move(Node node) {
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

    private ContextMenu menu(Node node) {
        ContextMenu menu = new ContextMenu();
        if (node.view() != null) menu.getItems().add(item("Open", () -> window.open(node)));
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
        try {
            var studies = window.context().studies();
            if (StudyService.DOMAINS.equals(node.view())) return List.of(item("New domain…", () -> window.addStudy(node, StudyService.Level.DOMAIN)));
            StudyService.Level level = studies.level(node);
            if (level != null) return level.inside().stream().map(l -> item("New " + l.toString().toLowerCase(java.util.Locale.ROOT) + "…", () -> window.addStudy(node, l))).toList();
        } catch (java.sql.SQLException e) {
            // The general entry below still works.
        }
        if (NewsService.ALL.equals(node.view())) {
            return List.of(item("Follow a new topic…", () -> window.news().follow(false)), item("Follow a new place…", () -> window.news().follow(true)));
        }
        return List.of(item("New sub-activity…", () -> newFolder(node)));
    }

    private final class Cell extends TreeCell<Node> {
        Cell() {
            setOnMouseClicked(e -> {
                if (isEmpty() || e.getButton() != MouseButton.PRIMARY || e.getTarget() instanceof javafx.scene.Node n && inArrow(n)) return;
                window.open(getItem());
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
