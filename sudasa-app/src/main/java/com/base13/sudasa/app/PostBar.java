package com.base13.sudasa.app;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.ai.AiRequest;
import com.base13.sudasa.core.posts.PostService;
import com.base13.sudasa.core.posts.PostService.Post;
import com.base13.sudasa.core.posts.PostService.Status;
import com.base13.sudasa.core.posts.PostType;

/** What is above the text of a post: how far it is, what is wrong with it, and what can be done with it. */
final class PostBar {

    private final MainWindow window;
    private final Node node;
    private final MarkdownEditor editor;
    private final VBox root = new VBox(8);
    private final ComboBox<Status> status = new ComboBox<>();
    private final Label size = new Label();
    private final Label unread = new Label();
    private final Label problems = new Label();
    private final PauseTransition check = new PauseTransition(Duration.millis(300));
    private Post post;
    private String wish = "";
    private boolean filling;

    PostBar(MainWindow window, Node node, Post post, MarkdownEditor editor) {
        this.window = window;
        this.node = node;
        this.post = post;
        this.editor = editor;
        status.getItems().setAll(Status.values());
        status.valueProperty().addListener((o, a, b) -> {
            if (filling || b == null) return;
            Dialogs.attempt("The status was not saved", () -> this.post = posts().status(this.post, b));
            fill();
        });
        size.getStyleClass().addAll("text-small", "text-muted");
        unread.setWrapText(true);
        unread.getStyleClass().add("warning");
        problems.setWrapText(true);
        problems.getStyleClass().add("text-small");

        Button finish = button("Approve and save to my folder", this::finish);
        finish.getStyleClass().add("accent");
        Button write = button("Write with AI…", this::write);
        write.disableProperty().bind(window.ai().running());
        MenuButton adapt = new MenuButton("Adapt for");
        for (PostType type : PostType.values()) if (type != post.type()) adapt.getItems().add(item(type.toString(), () -> adapt(type)));
        MenuButton chat = new MenuButton("Use my own chat", null, item("Copy everything for Claude or ChatGPT", () -> window.ai().copy(this::request)),
                item("Paste the answer", () -> window.ai().paste(this::request, this::written)));
        MenuButton more = new MenuButton("More", null, item("Show the material and its sources", this::showMaterial),
                item("Writing instructions for " + post.type().platform().label(), () -> Dialogs.attempt("The instructions could not be opened",
                        () -> window.openInstruction(posts().instructionsFor(post.type().platform())))),
                item("Go back to an earlier text…", this::earlier), item("Where it was published…", this::published));
        for (MenuButton m : List.of(adapt, chat, more)) m.setMinWidth(Region.USE_PREF_SIZE);
        FlowPane first = row(new Label(post.type().toString()), status, size);
        FlowPane second = row(write, chat, adapt, button("Copy the text", this::copy), finish, more);
        root.getChildren().setAll(first, second, unread, problems);
        root.setPadding(new Insets(10, 16, 10, 16));
        editor.source().textProperty().addListener((o, a, b) -> check.playFromStart());
        check.setOnFinished(e -> check());
        fill();
    }

    VBox root() { return root; }
    Post post() { return post; }
    ComboBox<Status> status() { return status; }

    private PostService posts() { return window.context().posts(); }
    private String text() { return editor.source().getText(); }

    private void fill() {
        filling = true;
        status.setValue(post.status());
        filling = false;
        unread.setText(post.writtenBy() == null ? "" : "Written by " + post.writtenBy() + ". Read and check it before you approve it.");
        unread.setVisible(post.writtenBy() != null);
        unread.setManaged(post.writtenBy() != null);
        check();
    }

    private void check() {
        size.setText(PostService.size(post.type(), text()) + (post.savedTo() == null ? "" : "  ·  saved as " + Path.of(post.savedTo()).getFileName()));
        List<String> wrong = PostService.problems(post.type(), text());
        problems.setText(String.join("  ", wrong));
        problems.setVisible(!wrong.isEmpty());
        problems.setManaged(!wrong.isEmpty());
    }

    private AiRequest request() throws Exception { return posts().request(post, wish, text(), window.context().settings().aiChoice()); }

    private void write() {
        Dialogs.ask("What should it say? You can leave this empty if there is a draft or material.", wish).ifPresent(typed -> {
            wish = typed;
            if (typed.isBlank() && post.material().isBlank() && PostService.pasteable(text()).isBlank()) {
                window.status("Say what the post is about first");
                return;
            }
            window.ai().ask("Your draft, its material", this::request, this::written);
        });
    }

    /** Puts AI text in the editor. What was there before can be brought back. */
    void written(String answer, String by) {
        Dialogs.attempt("The text was not added", () -> {
            posts().keepVersion(post, text());
            String clean = answer.strip().replaceFirst("\\A```(?:markdown|md)?\\R", "").replaceFirst("\\R```\\z", "").strip();
            editor.source().setText((clean.startsWith("# ") ? clean : "# " + node.title() + "\n\n" + clean) + "\n");
            editor.save();
            post = posts().writtenBy(post, by);
            fill();
        });
    }

    private void adapt(PostType type) {
        if (!editor.save()) return;
        window.newPost(type, node.title(), text(), post.sources().isBlank() ? "- [" + node.title().replaceAll("([\\[\\]\\\\])", "\\\\$1") + "](sudasa:" + node.id() + ")" : post.sources());
    }

    private void copy() {
        AiWork.toClipboard(PostService.pasteable(text()));
        window.status("Copied without formatting marks, ready to paste");
    }

    void finish() {
        if (!editor.save()) return;
        Dialogs.attempt("The post was not saved", () -> {
            List<String> wrong = PostService.problems(post.type(), text()).stream().filter(p -> !p.startsWith("Hints")).toList();
            if (!wrong.isEmpty() && !Dialogs.confirm("Save it anyway?", String.join(" ", wrong), "Save anyway")) return;
            Path file = posts().finish(post, text());
            post = posts().find(node).orElseThrow();
            fill();
            window.status("Saved in " + file.getParent());
        });
    }

    private void showMaterial() {
        TextArea area = new TextArea((post.sources().isBlank() ? "" : "Sources\n" + post.sources() + "\n\n")
                + (post.material().isBlank() ? "This post was not started from a news story, a study answer or a document." : post.material()));
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefSize(720, 480);
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("SuDasa");
        dialog.setHeaderText("What this post is based on");
        dialog.getDialogPane().setContent(area);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setResizable(true);
        dialog.initOwner(root.getScene().getWindow());
        dialog.showAndWait();
    }

    private record Earlier(PostService.Version version) {
        @Override public String toString() {
            String text = version.text().replaceAll("\\s+", " ");
            return DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault()).format(version.at()) + "  ·  " + text.substring(0, Math.min(60, text.length()));
        }
    }

    private void earlier() {
        Dialogs.attempt("The earlier text was not brought back", () -> {
            List<Earlier> all = posts().versions(post).stream().map(Earlier::new).toList();
            if (all.isEmpty()) {
                Dialogs.info("There is no earlier text", "SuDasa keeps your text each time AI writes a new one.");
                return;
            }
            var dialog = new javafx.scene.control.ChoiceDialog<>(all.getFirst(), all);
            dialog.setTitle("SuDasa");
            dialog.setHeaderText("Go back to");
            dialog.setGraphic(null);
            var chosen = dialog.showAndWait();
            if (chosen.isEmpty()) return;
            posts().keepVersion(post, text());
            editor.source().setText(chosen.get().version().text());
            editor.save();
        });
    }

    private void published() {
        Dialogs.ask("Address of the published post", post.publishedUrl()).ifPresent(address -> Dialogs.attempt("The address was not saved", () -> {
            post = posts().publishedAt(post, address);
            if (!post.publishedUrl().isEmpty()) post = posts().status(post, Status.PUBLISHED);
            fill();
        }));
    }

    private static FlowPane row(javafx.scene.Node... nodes) {
        FlowPane row = new FlowPane(8, 8, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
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
}
