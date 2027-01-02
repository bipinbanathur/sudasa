package com.base13.sudasa.app;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import com.base13.sudasa.core.AppContext;
import com.base13.sudasa.core.AppPaths;
import com.base13.sudasa.core.Node;
import com.base13.sudasa.core.PlanItem;
import com.base13.sudasa.core.Settings;

/** Drives the real window. Opens windows on screen, so it runs only with -Dsudasa.ui.tests=true. */
@EnabledIfSystemProperty(named = "sudasa.ui.tests", matches = "true")
class WindowTest {

    @TempDir Path temp;
    AppContext app;
    MainWindow window;
    Stage stage;
    final List<String> browsed = new ArrayList<>();

    @BeforeAll static void startToolkit() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        Platform.startup(ready::countDown);
        assertTrue(ready.await(20, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    static void await(String what, Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (fx(condition)) return;
            Thread.sleep(100);
        }
        fail("Timed out waiting for: " + what);
    }

    @BeforeEach void open() throws Exception {
        app = new AppContext(new AppPaths(temp.resolve("home")));
        fx(() -> {
            window = new MainWindow(app, browsed::add);
            Scene scene = new Scene(window.root(), 1240, 780);
            window.attach(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        fx(() -> { stage.close(); window.stopWork(); return null; });
        app.close();
    }

    void shot(String name) throws Exception {
        String folder = System.getProperty("sudasa.ui.shots");
        if (folder == null) return;
        Thread.sleep(700);
        Files.createDirectories(Path.of(folder));
        fx(() -> ImageIO.write(SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png",
                Path.of(folder, name + ".png").toFile()));
    }

    /** What is really on the screen. Windows draws the Edge browser itself, so a snapshot doesn't show it. */
    void screen(String name) throws Exception {
        String folder = System.getProperty("sudasa.ui.shots");
        if (folder == null || !System.getProperty("os.name").startsWith("Windows")) return;
        fx(() -> { stage.toFront(); return null; });
        Thread.sleep(700);
        var area = fx(() -> new java.awt.Rectangle((int) stage.getX(), (int) stage.getY(), (int) stage.getWidth(), (int) stage.getHeight()));
        System.setProperty("java.awt.headless", "false");
        ImageIO.write(new java.awt.Robot().createScreenCapture(area), "png", Path.of(folder, name + ".png").toFile());
    }

    Node node(String title) throws Exception {
        return app.workspace().all().stream().filter(n -> n.title().equals(title)).findFirst().orElseThrow();
    }

    MarkdownEditor current() {
        return (MarkdownEditor) window.tabs().getSelectionModel().getSelectedItem().getContent().getProperties().get(MarkdownEditor.class);
    }

    String rendered() {
        var doc = current().preview().view().getEngine().getDocument();
        return doc == null || doc.getElementById("c") == null ? "" : doc.getElementById("c").getTextContent();
    }

    @Test void writeAutosavePreviewAndReopen() throws Exception {
        shot("home");
        Node doc = app.workspace().createDocument(node("Blogs"), "Basic structure doctrine");
        Path file = app.workspace().documents().resolve(doc.file());
        Files.copy(getClass().getResourceAsStream("dot.png"), file.resolveSibling("dot.png"));
        fx(() -> { window.show(doc); return null; });
        fx(() -> {
            current().source().appendText("""
                    **Kesavananda Bharati v. State of Kerala** (1973) is the leading case. मूल संरचना

                    | Case | Year | Point |
                    |---|---|---|
                    | Golaknath | 1967 | Limits on amendment |
                    | Minerva Mills | 1980 | Balance of Parts III and IV |

                    - [x] Read the judgment
                    - [ ] Write a summary

                    > Parliament can amend, but not destroy, the basic structure.

                    [Web](https://example.com) [Self](sudasa:%d)

                    ![dot](dot.png)
                    """.formatted(doc.id()));
            return null;
        });
        await("autosave", () -> window.status().equals("Saved"));
        assertTrue(Files.readString(file).contains("Minerva Mills"));
        await("preview", () -> rendered().contains("Minerva Mills"));
        await("image", () -> Integer.valueOf(40).equals(current().preview().view().getEngine()
                .executeScript("document.querySelector('img').naturalWidth")));
        shot("split");

        fx(() -> current().preview().view().getEngine().executeScript("document.querySelector('a').click()"));
        assertEquals(List.of("https://example.com"), browsed);
        assertTrue(fx(() -> rendered().contains("Minerva Mills")));

        Files.writeString(file, "changed elsewhere");
        fx(() -> { current().reloadIfChangedOutside(); return null; });
        assertEquals("changed elsewhere", fx(() -> current().source().getText()));
    }

    @Test void searchOpensAResultAndDeleteClosesItsTab() throws Exception {
        Node doc = app.workspace().createDocument(node("Blogs"), "Inflation");
        app.workspace().documents().write(doc.file(), "Phillips curve");
        fx(() -> { window.runSearch("phillips"); return null; });
        await("results", () -> window.status().equals("1 result"));
        shot("search");
        fx(() -> { window.show(doc); return null; });
        assertEquals("Inflation", fx(() -> window.tabs().getSelectionModel().getSelectedItem().getText()));
        app.workspace().delete(doc);
        fx(() -> { window.closeMissing(); return null; });
        assertTrue(fx(() -> window.tabs().getTabs().stream().noneMatch(t -> t.getText().equals("Inflation"))));
    }

    @Test void settingsPagesAndDarkTheme() throws Exception {
        app.settings().addKnowledgeFolder(Files.createDirectories(temp.resolve("Law notes")).toString());
        SettingsPage page = fx(() -> window.openSettings());
        for (int i = 0; i < page.root().getTabs().size(); i++) {
            int index = i;
            fx(() -> { page.root().getSelectionModel().select(index); return null; });
            shot("settings-" + i);
        }
        app.settings().theme(Settings.Theme.DARK);
        fx(() -> {
            window.applyAppearance();
            window.openInstruction(app.instructions().list().get(3));
            return null;
        });
        await("skill preview", () -> rendered().contains("ratio decidendi"));
        shot("dark");
    }

    @Test void oneTabOrMany() throws Exception {
        Node doc = app.workspace().createDocument(node("Blogs"), "Reading list");
        fx(() -> { window.tree().refresh(); window.open(node("Research Notes")); window.open(node("Weekly")); return null; });
        assertEquals(List.of("Home", "Research Notes", "Dashboard"), titles());
        fx(() -> { window.open(node("Research Notes")); return null; });
        assertEquals(3, titles().size());
        shot("folder");

        app.settings().oneTab(true);
        fx(() -> { window.open(doc); current().source().setText("Not saved yet"); return null; });
        assertEquals(List.of("Reading list"), titles());
        for (String title : List.of("News", "Projects", "Domains", "Law", "Blogs", "Research Notes")) {
            fx(() -> { window.open(node(title)); return null; });
            assertEquals(1, titles().size(), title);
        }
        assertEquals("Not saved yet", app.workspace().documents().read(doc.file()).strip());
        fx(() -> { window.openSettings().select("General"); return null; });
        assertEquals(List.of("Settings"), titles());
        shot("one-tab");
        app.settings().oneTab(false);
        fx(() -> { window.open(doc); return null; });
        assertEquals(List.of("Settings", "Reading list"), titles());
    }

    private List<String> titles() throws Exception { return fx(() -> window.tabs().getTabs().stream().map(javafx.scene.control.Tab::getText).toList()); }

    @Test void restoreReloadsTheWindow() throws Exception {
        Path zip = app.backup(temp.resolve("out"));
        app.workspace().createActivity("Later");
        fx(() -> { window.tree().refresh(); return null; });
        app.restore(zip);
        fx(() -> { window.reloadEverything(); return null; });
        assertTrue(fx(() -> window.tree().view().getRoot().getChildren().stream().noneMatch(i -> i.getValue().title().equals("Later"))));
        assertEquals(1, fx(() -> window.tabs().getTabs().size()));
    }

    @Test void plansFromEntryToHome() throws Exception {
        LocalDate today = LocalDate.now();
        PlansPage year = fx(() -> window.openPlans("plans.year"));
        PlanItem goal = fx(() -> {
            year.quick().setText("Pass the LLB entrance");
            year.quick().fireEvent(new javafx.event.ActionEvent());
            return year.selected();
        });
        assertEquals("Pass the LLB entrance", goal.title());
        var plans = app.plans();
        PlanItem project = plans.createInside(goal, "Constitutional law");
        plans.update(plans.createInside(project, "Read the basic structure cases").withStatus(PlanItem.Status.COMPLETED));
        plans.update(plans.createInside(project, "Write notes").withPercent(40));
        plans.update(plans.createInside(goal, "Mock tests").withStatus(PlanItem.Status.BLOCKED));
        fx(() -> { year.refresh(); return null; });
        assertTrue(year.summary().startsWith("1 of 5 completed  ·  35% progress"), year.summary());

        // Typing survives a refresh and is stored when the selection moves.
        fx(() -> {
            year.select(project.id());
            year.detail().description().setText("Articles 13, 32 and 368");
            year.refresh();
            return null;
        });
        assertEquals("Articles 13, 32 and 368", fx(() -> year.detail().description().getText()));
        fx(() -> { year.select(goal.id()); return null; });
        assertEquals("Articles 13, 32 and 368", plans.find(project.id()).orElseThrow().description());
        fx(() -> { year.detail().status().setValue(PlanItem.Status.IN_PROGRESS); return null; });
        assertEquals(PlanItem.Status.IN_PROGRESS, plans.find(goal.id()).orElseThrow().status());
        plans.addComment(goal, "Form opens in March.");
        fx(() -> { year.refresh(); return null; });
        shot("plans-year");

        plans.createInside(goal, "Mock tests in January", PlanItem.Type.PROJECT, PlanItem.Period.MONTH, today);
        fx(() -> { year.refresh(); return null; });
        assertTrue(year.summary().startsWith("1 of 5 completed"), year.summary());
        PlansPage month = fx(() -> window.openPlans("plans.month"));
        fx(() -> { month.group().setValue(com.base13.sudasa.core.PlanService.GroupBy.GOAL); return null; });
        assertEquals("Pass the LLB entrance", fx(() -> month.table().getRoot().getChildren().getFirst().getValue().title()));
        assertTrue(month.summary().startsWith("0 of 1 completed"), month.summary());
        PlanItem quickProject = fx(() -> {
            month.type().setValue(PlanItem.Type.PROJECT);
            month.quick().setText("Kitchen repair");
            month.quick().fireEvent(new javafx.event.ActionEvent());
            return month.selected();
        });
        assertEquals(PlanItem.Type.PROJECT, quickProject.type());
        assertEquals(today.withDayOfMonth(today.lengthOfMonth()), quickProject.due());
        shot("plans-month-by-goal");
        fx(() -> { month.group().setValue(com.base13.sudasa.core.PlanService.GroupBy.CATEGORY); return null; });
        assertEquals("No category", fx(() -> month.table().getRoot().getChildren().getFirst().getValue().title()));
        fx(() -> { month.table().getSelectionModel().select(0); return null; });
        assertNull(fx(month::selected));
        fx(() -> { month.group().setValue(com.base13.sudasa.core.PlanService.GroupBy.NOTHING); window.openPlans("plans.year"); return null; });
        fx(() -> { year.detail().openNotes(); return null; });
        assertTrue(fx(() -> window.tabs().getSelectionModel().getSelectedItem().getText()).startsWith("Pass the LLB entrance"));
        fx(() -> { window.openDashboard(null).projects(); return null; });
        shot("dashboard-start");

        PlanItem late = plans.create("Renew passport", PlanItem.Period.DAY, today.minusDays(3), 1L);
        PlanItem gym = plans.create("Walk 30 minutes", PlanItem.Period.DAY, today, 3L);
        plans.update(gym.withRepeat(PlanItem.Repeat.DAILY));
        PlansPage day = fx(() -> window.openPlans("plans.day"));
        fx(() -> { day.select(gym.id()); return null; });
        shot("plans-day");
        fx(() -> { day.detail().status().setValue(PlanItem.Status.COMPLETED); return null; });
        assertEquals(2, plans.search("walk", 9).size());
        fx(() -> { window.openHome(); return null; });
        shot("home-plans");

        fx(() -> { window.openPlan(late); return null; });
        assertEquals(late.id(), fx(() -> window.openPlans(PlansPage.TASKS).selected().id()));
        shot("tasks-without-project");
        plans.delete(late);
        fx(() -> { window.openPlans(PlansPage.TASKS).refresh(); return null; });
        assertNull(fx(() -> window.openPlans(PlansPage.TASKS).selected()));
        for (String view : List.of("plans.month", "plans.week")) fx(() -> window.openPlans(view));
        fx(() -> { window.runSearch("articles 368"); return null; });
        await("plan found", () -> window.status().equals("1 result"));
    }

    @Test void studyFromFolderToNote() throws Exception {
        Path folder = Files.createDirectories(temp.resolve("Law notes").resolve("Constitution"));
        Files.writeString(folder.resolve("Basic structure.md"), """
                # The doctrine

                Kesavananda Bharati v. State of Kerala (1973) held that Parliament can amend any part of the Constitution
                but cannot alter its basic structure. The bench had thirteen judges and the majority was seven to six.

                # Later cases

                Minerva Mills (1980) struck down clauses of the 42nd Amendment, because a limited amending power is itself
                part of the basic structure.
                """);
        Files.writeString(folder.resolve("Contracts.txt"), "An offer becomes a promise when it is accepted.");
        Files.writeString(folder.resolve("Broken.pdf"), "not a pdf");
        SettingsPage settings = fx(() -> window.openSettings());
        app.settings().addKnowledgeFolder(temp.resolve("Law notes").toString());
        fx(() -> { window.knowledge().start(); settings.select("Knowledge base"); return null; });
        await("index", () -> window.knowledge().status().get().equals("2 documents ready to search"));
        shot("settings-knowledge");

        StudyPage page = fx(() -> { window.show(node("Law")); return window.openStudy(node("Law")); });
        // Reading in the linked folder needs no AI.
        fx(() -> { page.link(temp.resolve("Law notes").resolve("Constitution")); return null; });
        await("folder", () -> page.reader().tree().getRoot().getChildren().getFirst().getChildren().size() == 3);
        await("indexed again", () -> !window.knowledge().running().get());
        fx(() -> { page.reader().show(folder.resolve("Contracts.txt")); return null; });
        await("document text", () -> webText(page.reader().preview()).contains("offer becomes a promise"));
        fx(() -> { page.reader().show(folder.resolve("Broken.pdf")); return null; });
        await("problem", () -> webText(page.reader().preview()).contains("could not be read"));
        fx(() -> { page.reader().show(folder.resolve("Basic structure.md")); return null; });
        await("markdown", () -> webText(page.reader().preview()).contains("thirteen judges"));
        Node sub = app.studies().add(node("Law"), com.base13.sudasa.core.study.StudyService.Level.SUBDOMAIN, "Constitutional law");
        Node topic = app.studies().add(sub, com.base13.sudasa.core.study.StudyService.Level.TOPIC, "Basic structure");
        fx(() -> { page.refresh(); return null; });
        shot("study-read");
        StudyPage lesson = fx(() -> { window.show(topic); return window.openStudy(topic); });
        fx(() -> { lesson.learned(topic, app.studies().lesson(topic), List.of(), "## What it is\n\nA limit on amendment.", "test-model"); return null; });
        await("lesson", () -> text(lesson).contains("A limit on amendment"));
        shot("study-lesson");
        fx(() -> { window.show(node("Law")); window.openStudy(node("Law")); return null; });
        fx(() -> { page.question().setText("What is the basic structure doctrine?"); page.find(); return null; });
        await("passages", () -> page.boxes().size() == 2);
        assertTrue(fx(() -> page.askButton().isDisabled()));
        shot("study-found");

        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        List<String> sent = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch finish = new CountDownLatch(1);
        server.createContext("/", x -> {
            sent.add(new String(x.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            x.getResponseHeaders().add("Content-Type", "text/event-stream");
            x.sendResponseHeaders(200, 0);
            try (var out = x.getResponseBody()) {
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"## Basic structure\\n\\nParliament may **amend** the Constitution \"}}]}\n\n".getBytes());
                out.flush();
                if (sent.size() == 1) finish.await();
                else Thread.sleep(3000);
                out.write("data: {\"choices\":[{\"delta\":{\"content\":\"but not its basic structure [1].\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n".getBytes());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> Thread.ofPlatform().daemon().unstarted(r)));
        server.start();
        try {
            app.settings().aiChoice(Settings.AiChoice.LOCAL);
            app.settings().aiModel(Settings.AiChoice.LOCAL, "test-model");
            app.settings().localAddress("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            fx(() -> { page.refresh(); page.ask(); return null; });
            await("first words", () -> text(page).contains("Parliament may amend"));
            assertEquals(0, app.studies().entries(node("Law")).size());
            finish.countDown();
            await("answer kept", () -> page.shown() != null);
            assertTrue(sent.getFirst().contains("Kesavananda") && sent.getFirst().contains("ratio decidendi"));
            await("answer shown", () -> text(page).contains("Basic structure.md"));
            shot("study-answer");

            // A stopped answer keeps what had arrived.
            fx(() -> { page.question().setText("And after 1980?"); page.ask(); return null; });
            await("second answer", () -> text(page).contains("Parliament may amend") && page.shown() == null);
            fx(() -> { window.stopWork(); return null; });
            await("stopped", () -> page.shown() != null);
            assertTrue(page.shown().answer().contains("stopped before the end"));
        } finally {
            server.stop(0);
        }

        Node note = app.studies().saveAsNote(node("Law"), app.studies().entries(node("Law")).getLast());
        fx(() -> { window.show(note); return null; });
        assertEquals("Law", fx(() -> window.tabs().getSelectionModel().getSelectedItem().getText()));
        await("note on the page of its domain", () -> webText(page.notes().editor().preview()).contains("test-model on this computer"));
        assertEquals(List.of(note.id()), fx(() -> page.notes().list().getItems().stream().map(Node::id).toList()));
        shot("study-notes");
        app.studies().addOpen(node("Economics"), com.base13.sudasa.core.study.StudyMode.EXAMINER, "What moves the repo rate?");
        fx(() -> { window.open(node("Questions")); return null; });
        shot("study-open-questions");
        fx(() -> { window.runSearch("minerva mills"); return null; });
        await("found in folders", () -> window.status().equals("1 result"));
        app.settings().aiChoice(Settings.AiChoice.CLAUDE);
        fx(() -> {
            window.tabs().getTabs().removeIf(t -> "settings".equals(t.getUserData()));
            window.openSettings().select("AI");
            return null;
        });
        shot("settings-ai");
    }

    private static String item(String title, String link, String text) {
        return "<item><title>" + title + "</title><link>" + link + "</link><description>" + text + "</description><pubDate>"
                + java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).minusHours(1)) + "</pubDate></item>";
    }

    @Test void newsToAFinishedPost() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/page", x -> {
            byte[] body = ("<html><body><nav>Menu</nav><article><p>The Supreme Court held on Friday that the police need a court order before they ask a phone company for records. "
                    + "The bench of three judges agreed.</p><p>The case began when a journalist found that two years of call records had been copied without any order.</p>"
                    + "<p>The government has three months to change its rules, the court said.</p></article></body></html>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, body.length);
            try (x) { x.getResponseBody().write(body); }
        });
        server.createContext("/", x -> {
            String local = "http://127.0.0.1:" + x.getLocalAddress().getPort() + "/page/";
            boolean one = x.getRequestURI().getPath().equals("/one");
            byte[] body = ("<rss version=\"2.0\"><channel><title>" + (one ? "The Daily" : "The Courier") + "</title>"
                    + (one ? item("Supreme Court rules on privacy of phone records", local + "1", "The Supreme Court held that police need a court order.")
                            + item("Monsoon reaches Kerala early", local + "2", "Rain came a week before the usual date.")
                            : item("Supreme Court rules on privacy of phone records, police need order", local + "9", "A bench of three judges gave the ruling."))
                    + "</channel></rss>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, body.length);
            try (x) { x.getResponseBody().write(body); }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            Node all = app.workspace().all().stream().filter(n -> "news.all".equals(n.view())).findFirst().orElseThrow();
            NewsPage page = fx(() -> window.openNews(all));
            shot("news-empty");
            app.news().addSource(base + "/one", "", null);
            app.news().addSource(base + "/two", "", null);
            fx(() -> { window.news().collect(); return null; });
            await("news", () -> !window.news().running().get() && page.list().getItems().size() == 2);
            fx(() -> { page.list().getSelectionModel().select(page.list().getItems().stream().filter(s -> s.articles().size() == 2).findFirst().orElseThrow()); return null; });
            await("story shown", () -> webText(page.preview()).contains("three judges"));
            await("whole report", () -> webText(page.preview()).contains("two years of call records"));
            app.news().addTopic("Phone privacy", false, "phone records, call records");
            app.news().addTopic("Kerala", true, "Kochi, monsoon");
            fx(() -> { window.tree().refresh(); page.refresh(); return null; });
            fx(() -> { page.tags().setText("privacy"); page.note().setText("Useful for the LLB"); return page.save(); });
            assertEquals("privacy", app.news().search("privacy", 5).getFirst().lead().tags());
            shot("news-story");
        } finally {
            server.stop(0);
        }
        Node brief = app.news().saveBrief(app.news().brief(LocalDate.now(), 5));
        fx(() -> { window.show(brief); return null; });
        await("brief", () -> rendered().contains("Supreme Court rules on privacy"));
        shot("news-brief");
        fx(() -> { window.openHome(); return null; });
        shot("news-home");
        fx(() -> { window.runSearch("phone records"); return null; });
        await("found", () -> window.status().endsWith("results") || window.status().equals("1 result"));

        var story = app.news().search("privacy", 5).getFirst();
        Node post = app.posts().create(com.base13.sudasa.core.posts.PostType.LINKEDIN_POST, "Phone records and privacy",
                com.base13.sudasa.core.news.NewsService.reports(List.of(story)), com.base13.sudasa.core.news.NewsService.sources(story));
        fx(() -> { window.show(post); return null; });
        PostBar bar = fx(() -> (PostBar) window.tabs().getSelectionModel().getSelectedItem().getContent().getProperties().get(PostBar.class));
        fx(() -> { bar.written("```markdown\n# Phone records\n\nPolice now need a **court order**.\n\n#privacy #law\n```", "test-model"); return null; });
        assertTrue(Files.readString(app.workspace().documents().resolve(post.file())).startsWith("# Phone records"));
        assertEquals("test-model", bar.post().writtenBy());
        shot("post-draft");
        Path folder = Files.createDirectories(temp.resolve("LinkedIn"));
        app.settings().outputFolder(Settings.Platform.LINKEDIN, folder.toString());
        fx(() -> { bar.finish(); return null; });
        assertEquals(com.base13.sudasa.core.posts.PostService.Status.APPROVED, bar.post().status());
        try (var files = Files.walk(folder)) {
            Path ready = files.filter(f -> f.toString().endsWith(".txt")).findFirst().orElseThrow();
            assertTrue(Files.readString(ready).contains("Police now need a court order."));
        }
        shot("post-finished");
        fx(() -> { window.open(app.workspace().all().stream().filter(n -> "social.all".equals(n.view())).findFirst().orElseThrow()); return null; });
        shot("posts");
    }

    private javafx.scene.control.TreeItem<Node> entry(String view) { return window.tree().findView(window.tree().view().getRoot(), view); }

    private List<String> inside(javafx.scene.control.TreeItem<Node> item) { return item.getChildren().stream().map(i -> i.getValue().title()).toList(); }

    @Test void newsWebsitesInTheSafeBrowser() throws Exception {
        List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            asked.add(x.getRequestURI().getPath());
            byte[] body = ("""
                    <html><body><h1>The Daily %s</h1><p style="font-size:24px">കേരളത്തിൽ കനത്ത മഴ; സ്ത്രീകൾക്ക് മുന്നറിയിപ്പ്, ക്ഷേമ പദ്ധതി ന്യൂഡൽഹി</p><div class="ad-banner">Buy this</div>
                    <div id="welcome-popup" style="position:fixed;left:0;top:0;right:0;bottom:0;background:#fc0">Subscribe to our newsletter</div><script src="/pagead/show.js"></script>
                    <video id="v" autoplay src="/film.mp4"></video><audio src="/song.mp3" autoplay></audio><iframe src="/advert"></iframe>
                    <a id="next" target="_blank" href="/story">Read on</a>
                    <script>
                      var w = window.open('/popup'); document.title = 'popup ' + (w ? 'opened' : 'blocked'); alert('Hello');
                      setTimeout(function () { var f = document.createElement('iframe'); f.src = '/late'; document.body.appendChild(f); }, 200);
                    </script></body></html>""").formatted(x.getRequestURI().getPath()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            x.sendResponseHeaders(200, body.length);
            try (x) { x.getResponseBody().write(body); }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            Node world = node("World");
            var one = app.news().save(new com.base13.sudasa.core.news.NewsService.Site(0, world.id(), "The Daily", base + "/one"));
            app.news().save(new com.base13.sudasa.core.news.NewsService.Site(0, world.id(), "The Zenith", base + "/two"));
            fx(() -> { window.tree().refresh(world.id()); window.open(entry("site:" + one.id()).getValue()); return null; });
            assertEquals(java.util.Set.of("The Daily", "The Zenith"), java.util.Set.copyOf(fx(() -> inside(entry("site:" + one.id()).getParent()))));
            var page = (BrowserPage) fx(() -> window.tabs().getSelectionModel().getSelectedItem().getContent().getProperties().get(Page.class));
            await("website", () -> "popup blocked".equals(page.shown().surface().title.get()));
            Thread.sleep(1200);
            String count = "document.title = 'left ' + document.querySelectorAll('video,audio,iframe').length + [...document.querySelectorAll('.ad-banner,#welcome-popup')].filter(function (e) { return e.offsetWidth > 0; }).length";
            fx(() -> { page.shown().surface().run(count); return null; });
            await("everything that disturbs is gone", () -> "left 00".equals(page.shown().surface().title.get()));
            screen("news-browser-screen");
            shot("news-browser");
            fx(() -> { page.shown().surface().run("window.__sudasaClean(false); " + count); return null; });
            await("adverts shown when asked", () -> "left 02".equals(page.shown().surface().title.get()));
            fx(() -> { page.shown().surface().run("document.getElementById('next').click()"); return null; });
            await("link in the same page", () -> page.shown().surface().address.get().endsWith("/story"));
            fx(() -> { window.openSites(world); return null; });
            assertEquals(2, fx(() -> page.root().getTabs().size()));
            assertFalse(asked.contains("/two"), "Only the website that is looked at is loaded");
            fx(() -> { page.root().getSelectionModel().select(browserTab(page, "The Zenith")); return null; });
            await("second website", () -> page.shown().surface().address.get().endsWith("/two") && "popup blocked".equals(page.shown().surface().title.get()));
            assertFalse(asked.contains("/popup"));
            if (System.getProperty("os.name").startsWith("Windows")) {
                EdgeSurface edge = assertInstanceOf(EdgeSurface.class, fx(() -> page.shown().surface()));
                Object websites = fx(() -> window.tabs().getSelectionModel().getSelectedItem());
                await("website on the screen", edge::onScreen);
                fx(() -> { window.openHome(); return null; });
                await("website hidden behind another tab", () -> !edge.onScreen());
                fx(() -> { window.tabs().getSelectionModel().select((javafx.scene.control.Tab) websites); return null; });
                await("website back", edge::onScreen);
                for (String never : List.of("/advert", "/late", "/film.mp4", "/song.mp3", "/pagead/show.js")) assertFalse(asked.contains(never), never);
            }
            assertTrue(browsed.isEmpty());
            app.settings().oneTab(true);
            fx(() -> { window.open(entry("site:" + one.id()).getValue()); return null; });
            assertEquals(1, fx(() -> page.root().getTabs().size()));
            fx(() -> { window.openHome(); return null; });
        } finally {
            server.stop(0);
        }
    }

    private static javafx.scene.control.Tab browserTab(BrowserPage page, String title) {
        return page.root().getTabs().stream().filter(t -> t.getText().equals(title)).findFirst().orElseThrow();
    }

    @Test void projectWithGoalsContactsAndTasks() throws Exception {
        var plans = app.plans();
        LocalDate today = LocalDate.now();
        var category = plans.categories().getFirst();
        PlanItem house = plans.createProject("House repair", "HR-1", "Personal", category.id(), today, today.plusDays(60), 25000000L);
        PlanItem other = plans.createProject("Book a trip", "", "", null, today, null, null);
        PlanItem loose = plans.create("Pay the phone bill", PlanItem.Type.TASK, PlanItem.Period.DAY, today, null);
        fx(() -> { window.tree().refresh(); window.open(node("Projects")); return null; });
        assertEquals(List.of("Dashboard", "Tasks"), fx(() -> inside(entry("plans.all")).subList(0, 2)));
        for (String gone : List.of("By date", "Plan notes", "Everything")) assertFalse(fx(() -> inside(entry("plans.all"))).contains(gone), gone);
        assertEquals(List.of("Dashboard", "House repair", "Tasks"), List.of(fx(() -> inside(entry("plans.all")).getFirst()), fx(() -> entry("project:" + house.id()).getValue().title()), fx(() -> entry("plans.tasks").getValue().title())));
        assertEquals(List.of(other.title()), fx(() -> inside(entry("projects.category:0"))));

        fx(() -> { window.open(entry("project:" + house.id()).getValue()); return null; });
        ProjectPage page = fx(() -> window.openProject(house.id()));
        shot("project-general");
        fx(() -> { page.select("Goals"); page.goals().quick().setText("Dry walls before the monsoon"); page.goals().quick().fireEvent(new javafx.event.ActionEvent()); return null; });
        PlanItem goal = fx(() -> page.goals().selected());
        assertEquals(PlanItem.Type.GOAL, goal.type());
        shot("project-goals");
        var mason = plans.save(new com.base13.sudasa.core.PlanService.Contact(0, house.id(), "Ravi", "Supplier", "98000 00000", "ravi@example.com", ""));
        fx(() -> { page.select("Contacts"); return null; });
        assertEquals(1, fx(() -> page.people().getItems().size()));
        shot("project-contacts");
        fx(() -> { page.select("Tasks"); page.tasks().quick().setText("Plaster the north wall"); page.tasks().quick().fireEvent(new javafx.event.ActionEvent()); return null; });
        PlanItem task = fx(() -> page.tasks().selected());
        plans.update(task.withDetails(task.details().withGoal(goal.id()).withContact(mason.id()).withEstimated(8000000L).withActual(7550000L)));
        fx(() -> {
            page.refresh();
            page.tasks().type().setValue(PlanItem.Type.SUBTASK);
            page.tasks().quick().setText("Buy cement");
            page.tasks().quick().fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        PlanItem sub = fx(() -> page.tasks().selected());
        assertEquals(task.id(), sub.parentId());
        shot("project-sub-task");
        fx(() -> { page.tasks().select(task.id()); return null; });
        shot("project-task");
        fx(() -> { page.tasks().table().getSelectionModel().clearSelection(); return null; });
        shot("project-tasks");

        fx(() -> { page.tasks().select(task.id()); page.tasks().detail().openNotes(); return null; });
        assertEquals("House repair", fx(() -> window.tabs().getSelectionModel().getSelectedItem().getText()));
        fx(() -> { page.notes().editor().source().setText("# Plaster\n\nUse lime, not cement."); return null; });
        assertTrue(fx(() -> page.notes().save()));
        assertEquals(1, fx(() -> page.notes().list().getItems().size()));
        shot("project-notes");

        fx(() -> { window.openPlan(sub); return null; });
        assertEquals(sub.id(), fx(() -> page.tasks().selected().id()));
        fx(() -> { window.openPlan(loose); return null; });
        assertEquals(loose.id(), fx(() -> window.openPlans(PlansPage.TASKS).selected().id()));
        DashboardPage dashboard = fx(() -> window.openDashboard(null));
        assertEquals(2, fx(() -> dashboard.table().getItems().size()));
        fx(() -> { window.tree().expand("project:" + house.id()); return null; });
        shot("projects-dashboard");
        assertEquals(1, fx(() -> window.openDashboard(category.id()).table().getItems().size()));
        plans.delete(house);
        fx(() -> { window.projectDeleted(house.id()); return null; });
        assertNull(fx(() -> entry("project:" + house.id())));
    }

    private static void pdf(Path file, int pages) throws Exception {
        try (var doc = new org.apache.pdfbox.pdmodel.PDDocument()) {
            for (int i = 1; i <= pages; i++) {
                var page = new org.apache.pdfbox.pdmodel.PDPage();
                doc.addPage(page);
                try (var out = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, page)) {
                    out.beginText();
                    out.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 24);
                    out.newLineAtOffset(72, 700);
                    out.showText("Page " + i + " of the handbook");
                    out.endText();
                }
            }
            doc.save(file.toFile());
        }
    }

    @Test void referenceAndLearningFiles() throws Exception {
        Path folder = Files.createDirectories(temp.resolve("Handbooks"));
        Path deep = Files.createDirectories(folder.resolve("Tax").resolve("Forms"));
        pdf(folder.resolve("Guide.pdf"), 5);
        Path md = Files.writeString(folder.resolve("Notes.md"), "# Notes\r\n\r\nFirst line\r\n");
        Path html = Files.writeString(deep.resolve("Rates.html"), "<!DOCTYPE html>\n<html><head><title>Rates</title><script>document.title='ran'</script></head>\n<body class=\"x\">\n<h1>Rates</h1><p id=\"p\">Five percent</p>\n</body></html>\n");
        Files.writeString(folder.resolve("Ignored.xyz"), "no");
        Files.writeString(folder.resolve("index.html"), "<h1>Start here</h1>");
        var category = app.reference().save(new com.base13.sudasa.core.library.ReferenceService.Category(0, "Tax law", folder));
        fx(() -> { window.tree().refresh(); window.open(node("Reference")); return null; });
        shot("reference-start");
        String top = "reference:" + category.id();
        fx(() -> { window.tree().expand(top); return null; });
        await("files in the tree", () -> inside(entry(top)).equals(List.of("index.html", "Tax", "Guide.pdf", "Notes.md")));
        fx(() -> { window.tree().expand("folder:" + folder.resolve("Tax")); return null; });
        await("folder in the folder", () -> entry("folder:" + deep) != null);
        fx(() -> { window.tree().expand("folder:" + deep); return null; });
        await("deep file", () -> entry("file:" + html) != null);

        fx(() -> { window.open(entry("file:" + folder.resolve("Guide.pdf")).getValue()); return null; });
        FilePage pdf = fx(this::file);
        await("pages", () -> pdf.pdf().pageCount() == 5 && pdf.pdf().drawnPages() > 0);
        shot("reference-pdf");

        fx(() -> { window.open(entry("file:" + md).getValue()); return null; });
        FilePage notes = fx(this::file);
        fx(() -> { notes.markdown().source().appendText("Second line"); return notes.save(); });
        assertEquals("# Notes\r\n\r\nFirst line\r\nSecond line", Files.readString(md).stripTrailing());

        fx(() -> { window.open(entry("file:" + html).getValue()); return null; });
        FilePage page = fx(this::file);
        await("web page", () -> page.html().view().getEngine().getDocument() != null && page.html().view().getEngine().getDocument().getElementById("p") != null);
        assertNotEquals("ran", fx(() -> page.html().view().getEngine().getTitle()));
        String before = Files.readString(html);
        fx(page::save);
        assertEquals(before, Files.readString(html));
        fx(() -> { page.html().show(true, false); return null; });
        await("writing", () -> "true".equals(String.valueOf(page.html().view().getEngine().executeScript("document.body.isContentEditable"))));
        fx(() -> page.html().view().getEngine().executeScript("document.getElementById('p').textContent='Twelve percent'; document.body.dispatchEvent(new Event('input', {bubbles: true}))"));
        shot("reference-html");
        fx(page::save);
        assertEquals(before.replace("Five percent", "Twelve percent"), Files.readString(html));
        try (var kept = Files.list(app.paths().backups().resolve("Files before editing"))) { assertEquals(2, kept.count()); }

        // Learning shows the folder of a domain in the same way.
        Node law = node("Law");
        app.studies().link(law, folder.toString());
        fx(() -> { window.tree().refresh(law.id()); window.tree().view().getSelectionModel().getSelectedItem().setExpanded(true); return null; });
        await("domain", () -> inside(window.tree().view().getSelectionModel().getSelectedItem()).contains("Guide.pdf"));
        assertEquals("Learning", fx(() -> window.tree().view().getSelectionModel().getSelectedItem().getParent().getValue().title()));
        fx(() -> { window.openPath(md); return null; });
        for (String gone : List.of("Research Notes", "Questions")) assertFalse(fx(() -> inside(window.tree().view().getRoot().getChildren().stream().filter(i -> "Learning".equals(i.getValue().title())).findFirst().orElseThrow())).contains(gone), gone);
        shot("learning-tree");
        fx(() -> { window.study(law, md); return null; });
        await("study page", () -> webText(window.openStudy(law).reader().preview()).contains("Second line"));
        assertEquals("# Notes\r\n\r\nFirst line\r\nSecond line", Files.readString(md).stripTrailing());
    }

    private FilePage file() { return (FilePage) window.tabs().getSelectionModel().getSelectedItem().getContent().getProperties().get(Page.class); }

    private static String webText(Preview preview) {
        var doc = preview.view().getEngine().getDocument();
        return doc == null || doc.getElementById("c") == null ? "" : doc.getElementById("c").getTextContent();
    }

    static String text(StudyPage page) {
        var doc = page.answer().view().getEngine().getDocument();
        return doc == null || doc.getElementById("c") == null ? "" : doc.getElementById("c").getTextContent();
    }
}
