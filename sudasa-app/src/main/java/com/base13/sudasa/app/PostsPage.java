package com.base13.sudasa.app;

import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.Settings.Platform;
import com.base13.sudasa.core.posts.PostService;
import com.base13.sudasa.core.posts.PostService.Listed;
import com.base13.sudasa.core.posts.PostType;

/** The posts for one platform, or for all, by how far they are. */
final class PostsPage implements Page {

    private final MainWindow window;
    private final Platform platform;
    private final VBox content = new VBox(8);
    private final ScrollPane root = new ScrollPane(content);

    PostsPage(MainWindow window, Node node) {
        this.window = window;
        this.platform = PostService.platform(node).orElse(null);
        content.setPadding(new Insets(24, 32, 32, 32));
        root.setFitToWidth(true);
    }

    ScrollPane root() { return root; }
    String title() { return platform == null ? "All posts" : platform.label(); }

    @Override public void refresh() {
        Label title = new Label(title());
        title.getStyleClass().add("title-2");
        FlowPane add = new FlowPane(8, 8);
        add.setAlignment(Pos.CENTER_LEFT);
        for (PostType type : platform == null ? List.of(PostType.values()) : PostType.of(platform)) {
            Button b = new Button("New " + (platform == null && type.platform() != Platform.BLOGS ? type.platform().label() + " " : "") + type.label().toLowerCase(java.util.Locale.ROOT) + "…");
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setOnAction(e -> window.newPost(type, "", "", ""));
            add.getChildren().add(b);
        }
        Label note = new Label("SuDasa never publishes anything. Finished posts are saved in the folders you chose in Settings, and you publish them yourself. "
                + "To start from a news story, a study answer or a document, choose Make a post there.");
        note.setWrapText(true);
        note.getStyleClass().add("text-muted");
        content.getChildren().setAll(title, note, add);
        Dialogs.attempt("The posts could not be loaded", () -> {
            List<Listed> posts = window.context().posts().posts(platform);
            for (PostService.Status status : PostService.Status.values()) {
                List<Listed> some = posts.stream().filter(p -> p.post().status() == status).toList();
                if (some.isEmpty()) continue;
                Label heading = new Label(status + " (" + some.size() + ")");
                heading.getStyleClass().add("title-4");
                heading.setPadding(new Insets(16, 0, 0, 0));
                content.getChildren().add(heading);
                for (Listed p : some) content.getChildren().add(row(p));
            }
        });
    }

    private HBox row(Listed p) {
        Hyperlink link = new Hyperlink(p.node().title());
        link.setOnAction(e -> window.show(p.node()));
        Label detail = new Label((platform == null ? p.post().type().toString() : p.post().type().label()) + Optional.ofNullable(p.post().publishedOn())
                .map(d -> "  ·  published " + PlansPage.DATE.format(d)).orElse("") + (p.post().writtenBy() == null ? "" : "  ·  written by AI, not checked yet"));
        detail.setMinWidth(Region.USE_PREF_SIZE);
        detail.getStyleClass().addAll("text-small", "text-muted");
        HBox row = new HBox(10, link, detail);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
