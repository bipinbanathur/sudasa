package sudasa.app;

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
import sudasa.core.AppContext;
import sudasa.core.AppPaths;
import sudasa.core.Node;
import sudasa.core.PlanItem;
import sudasa.core.Settings;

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
        Node doc = app.workspace().createDocument(node("Law"), "Basic structure doctrine");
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
        Node doc = app.workspace().createDocument(node("Economics"), "Inflation");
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
        for (int i = 0; i < 8; i++) {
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

        // Notes open as a document in the tree.
        fx(() -> { year.detail().openNotes(); return null; });
        assertEquals("Pass the LLB entrance", fx(() -> window.tabs().getSelectionModel().getSelectedItem().getText()));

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
        assertEquals(late.id(), fx(() -> window.openPlans(PlansPage.ALL).selected().id()));
        shot("plans-all");
        plans.delete(late);
        fx(() -> { window.openPlans(PlansPage.ALL).refresh(); return null; });
        assertNull(fx(() -> window.openPlans(PlansPage.ALL).selected()));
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
        await("note", () -> rendered().contains("test-model on this computer"));
        app.studies().addOpen(node("Economics"), sudasa.core.study.StudyMode.EXAMINER, "What moves the repo rate?");
        fx(() -> { window.open(node("Questions")); return null; });
        shot("study-open-questions");
        fx(() -> { window.open(node("Subjects")); return null; });
        shot("study-subjects");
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

    static String text(StudyPage page) {
        var doc = page.answer().view().getEngine().getDocument();
        return doc == null || doc.getElementById("c") == null ? "" : doc.getElementById("c").getTextContent();
    }
}
