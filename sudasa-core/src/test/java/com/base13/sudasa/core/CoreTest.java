package com.base13.sudasa.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoreTest {

    @TempDir Path temp;
    AppContext app;
    Workspace ws;

    @BeforeEach void open() throws Exception {
        app = new AppContext(new AppPaths(temp.resolve("home")));
        ws = app.workspace();
    }

    @AfterEach void close() throws Exception { app.close(); }

    void reopen() throws Exception { app.close(); open(); }

    Node named(String title) throws SQLException {
        return ws.all().stream().filter(n -> n.title().equals(title)).findFirst().orElseThrow();
    }

    List<String> childrenOf(Node parent) throws SQLException {
        return ws.all().stream().filter(n -> parent.id() == (n.parentId() == null ? -1 : n.parentId())).map(Node::title).toList();
    }

    @Test void firstRunCreatesTheActivitiesOnce() throws Exception {
        List<String> expected = List.of("News", "Projects", "Reference", "Learning", "Social Media Posts");
        assertEquals(expected, ws.all().stream().filter(n -> n.parentId() == null).map(Node::title).toList());
        assertEquals(List.of("Law", "Technology", "Economics"), childrenOf(named("Domains")));
        reopen();
        assertEquals(expected, ws.all().stream().filter(n -> n.parentId() == null).map(Node::title).toList());
    }

    @Test void deletedStandardActivityStaysDeletedAfterRestart() throws Exception {
        ws.delete(named("News"));
        reopen();
        assertTrue(ws.all().stream().noneMatch(n -> n.module().equals("news")));
    }

    @Test void documentsSurviveRestart() throws Exception {
        Node activity = ws.createActivity("Health");
        Node doc = ws.createDocument(ws.createFolder(activity, "Diet"), "Meal: plan / week?");
        ws.documents().write(doc.file(), "नमस्ते text");
        reopen();
        assertEquals("नमस्ते text", ws.documents().read(named("Meal: plan / week?").file()));
        assertFalse(doc.file().matches(".*[:?*<>|\"].*"));
    }

    @Test void documentsWithTheSameTitleGetDifferentFiles() throws Exception {
        Node plans = named("Projects");
        assertNotEquals(ws.createDocument(plans, "Same").file(), ws.createDocument(plans, "Same").file());
    }

    @Test void namesAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> ws.createActivity("  "));
        assertThrows(IllegalArgumentException.class, () -> ws.createActivity("x".repeat(201)));
    }

    @Test void deleteAndRestoreBringBackOnlyWhatWasDeletedTogether() throws Exception {
        Node folder = ws.createFolder(named("Projects"), "Trip");
        Node first = ws.createDocument(folder, "First");
        ws.createDocument(folder, "Second");
        ws.delete(first);
        ws.delete(folder);
        assertEquals(List.of("Trip", "First"), ws.deleted().stream().map(Node::title).toList());
        assertThrows(IllegalArgumentException.class, () -> ws.restore(first));
        ws.restore(folder);
        assertEquals(List.of("Second"), childrenOf(folder));
        ws.restore(first);
        assertEquals(List.of("First", "Second"), childrenOf(folder));
    }

    @Test void reorderAndMove() throws Exception {
        Node plans = named("Projects");
        assertEquals(List.of("Daily", "Weekly", "Monthly", "Yearly"), childrenOf(plans));
        ws.reorder(named("Yearly"), -1);
        assertEquals(List.of("Daily", "Weekly", "Yearly", "Monthly"), childrenOf(plans));
        ws.reorder(named("Daily"), -1);
        assertEquals("Daily", childrenOf(plans).getFirst());

        Node subjects = named("Domains");
        assertThrows(IllegalArgumentException.class, () -> ws.move(subjects, named("Law")));
        Node doc = ws.createDocument(named("Law"), "Contracts");
        ws.move(named("Law"), plans);
        assertEquals("plans", ws.find(doc.id()).orElseThrow().module());
        assertEquals("Projects › Law", ws.location(ws.find(doc.id()).orElseThrow()));
    }

    @Test void searchFindsTitlesAndTextIncludingOutsideEdits() throws Exception {
        Node doc = ws.createDocument(named("Law"), "Basic structure");
        Files.writeString(ws.documents().resolve(doc.file()), "Kesavananda Bharati, 1973");
        assertEquals(doc.id(), ws.search("bharati 1973", 10).getFirst().node().id());
        assertEquals("Kesavananda Bharati, 1973", ws.search("kesavananda", 10).getFirst().excerpt());
        assertEquals(1, ws.search("STRUCTURE", 10).size());
        assertEquals(1, ws.search("structure 1973", 10).size());
        assertTrue(ws.search("absent", 10).isEmpty());
        assertTrue(ws.search("  ", 10).isEmpty());
        ws.delete(doc);
        assertTrue(ws.search("bharati", 10).isEmpty());
    }

    @Test void saveKeepsAnOutsideEdit() throws Exception {
        Path file = temp.resolve("a.md");
        Files.writeString(file, "one");
        assertNull(DocumentStore.saveChecked(file, "one", "two"));
        Files.writeString(file, "edited elsewhere");
        Path kept = DocumentStore.saveChecked(file, "two", "three");
        assertEquals("three", Files.readString(file));
        assertEquals("edited elsewhere", Files.readString(kept));
        try (Stream<Path> files = Files.list(temp)) {
            assertTrue(files.noneMatch(f -> f.toString().endsWith(".tmp")));
        }
    }

    @Test void documentPathsCannotLeaveTheDocumentsFolder() {
        assertThrows(IllegalArgumentException.class, () -> ws.documents().resolve("../sudasa.db"));
    }

    @Test void settingsAreValidatedAndKept() throws Exception {
        Settings s = app.settings();
        s.theme(Settings.Theme.DARK);
        assertThrows(IllegalArgumentException.class, () -> s.fontSize(99));
        Path kb = Files.createDirectories(temp.resolve("kb/law"));
        s.addKnowledgeFolder(kb.toString());
        assertThrows(IllegalArgumentException.class, () -> s.addKnowledgeFolder(kb.toString()));
        assertThrows(IllegalArgumentException.class, () -> s.addKnowledgeFolder(kb.getParent().toString()));
        assertThrows(IllegalArgumentException.class, () -> s.addKnowledgeFolder("relative"));
        assertThrows(IllegalArgumentException.class, () -> s.addKnowledgeFolder(temp.resolve("missing").toString()));
        s.outputFolder(Settings.Platform.BLOGS, kb.toString());
        assertThrows(IllegalArgumentException.class, () -> s.outputFolder(Settings.Platform.YOUTUBE, temp.resolve("no").toString()));
        reopen();
        assertEquals(Settings.Theme.DARK, app.settings().theme());
        assertEquals(List.of(new Settings.KnowledgeFolder(kb.toString(), "law")), app.settings().knowledgeFolders());
        assertEquals(kb.toString(), app.settings().outputFolder(Settings.Platform.BLOGS));
        assertEquals("", app.settings().outputFolder(Settings.Platform.YOUTUBE));
    }

    @Test void instructionFilesAreCreatedOnceAndExtendable() throws Exception {
        assertEquals(List.of("CLAUDE.md", "AGENTS.md", "Skill: economics", "Skill: law", "Skill: technology"),
                app.instructions().list().stream().map(Object::toString).toList());
        app.instructions().addSkill("World History");
        assertThrows(IllegalArgumentException.class, () -> app.instructions().addSkill("world history"));
        Files.delete(app.paths().instructions().resolve("skills/law/SKILL.md"));
        reopen();
        assertTrue(app.instructions().list().stream().noneMatch(e -> e.label().equals("Skill: law")));
        assertTrue(app.instructions().list().stream().anyMatch(e -> e.label().equals("Skill: world-history")));
    }

    @Test void backupAndRestoreRoundTrip() throws Exception {
        Node doc = ws.createDocument(named("Projects"), "Goals");
        ws.documents().write(doc.file(), "before");
        Path zip = app.backup(temp.resolve("out"));
        ws.documents().write(doc.file(), "after");
        ws.createActivity("Added later");
        Path safety = app.restore(zip);
        ws = app.workspace();
        assertEquals("before", ws.documents().read(named("Goals").file()));
        assertTrue(ws.all().stream().noneMatch(n -> n.title().equals("Added later")));
        app.restore(safety);
        ws = app.workspace();
        assertEquals("after", ws.documents().read(named("Goals").file()));
        named("Added later");
        try (Stream<Path> files = Files.list(app.paths().home())) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().startsWith(".re") || f.getFileName().toString().startsWith(".backup")));
        }
    }

    @Test void badBackupsAreRefusedAndChangeNothing() throws Exception {
        ws.createActivity("Keep me");
        Path text = Files.writeString(temp.resolve("x.zip"), "not a zip");
        assertThrows(IOException.class, () -> app.restore(text));
        Path evil = temp.resolve("evil.zip");
        try (OutputStream out = Files.newOutputStream(evil); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("documents/../../escaped.txt"));
            zip.write(1);
        }
        assertThrows(IOException.class, () -> app.restore(evil));
        assertFalse(Files.exists(temp.resolve("home/escaped.txt")));
        named("Keep me");
    }

    @Test void onlyOneCopyCanOpenTheData() {
        assertThrows(AppContext.AlreadyRunningException.class, () -> new AppContext(app.paths()));
    }

    @Test void newerDataIsRefused() throws Exception {
        Path file = temp.resolve("new.db");
        try (Database db = new Database(file)) { db.update("PRAGMA user_version = 99"); }
        assertThrows(SQLException.class, () -> new Database(file));
    }

    @Test void markdownIsRenderedSafely() {
        MarkdownRenderer md = new MarkdownRenderer();
        String html = md.toHtml("""
                | a | b |
                |---|---|
                | 1 | 2 |

                - [x] done

                ~~old~~ [item](sudasa:12) [bad](javascript:alert(1)) <script>x</script>

                ```java
                int a;
                ```
                """);
        assertTrue(html.contains("<table>"));
        assertTrue(html.contains("type=\"checkbox\""));
        assertTrue(html.contains("<del>old</del>"));
        assertTrue(html.contains("href=\"sudasa:12\""));
        assertTrue(html.contains("language-java"));
        assertFalse(html.contains("javascript:"));
        assertFalse(html.contains("<script>"));
        assertEquals("<h1>Law</h1>\n", md.toHtml("---\nname: law\ndescription: x\n---\n\n# Law"));
        assertTrue(md.toHtml("---\ntext").contains("<hr"));
    }

    @Test void olderDataGetsTheNewPages() throws Exception {
        Path file = temp.resolve("older.db");
        try (Database old = new Database(file, Database.MIGRATIONS.subList(0, 3))) {
            for (String[] top : new String[][] {{"news", "News", "World", "Saved Articles"}, {"social", "Social Media Posts", "LinkedIn", "My own"}}) {
                long id = old.insert("INSERT INTO node(module, kind, title, position, created_at, updated_at) VALUES (?, 'ACTIVITY', ?, 0, 0, 0)", top[0], top[1]);
                for (int i = 2; i < 4; i++) {
                    old.update("INSERT INTO node(parent_id, module, kind, title, position, created_at, updated_at) VALUES (?, ?, 'FOLDER', ?, 0, 0, 0)", id, top[0], top[i]);
                }
            }
        }
        try (Database now = new Database(file)) {
            assertEquals(java.util.Arrays.asList("news.all", "news.topic", "news.saved", "social.all", "social.LINKEDIN", null),
                    now.query("SELECT view FROM node ORDER BY id", r -> r.getString(1)));
        }
    }

    @Test void dataFromTheVersionBeforeKeepsItsPlansTopicsAndFolders() throws Exception {
        Path file = temp.resolve("before.db");
        try (Database old = new Database(file, Database.MIGRATIONS.subList(0, 4))) {
            String add = "INSERT INTO node(id, parent_id, module, kind, title, view, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0)";
            old.update(add, 1, null, "plans", "ACTIVITY", "Plans", "plans.all", 0);
            String[][] plans = {{"Annual", "plans.year"}, {"Monthly", "plans.month"}, {"Weekly", "plans.week"}, {"Daily", "plans.day"}, {"Plan notes", null}};
            for (int i = 0; i < plans.length; i++) old.update(add, 2 + i, 1, "plans", "FOLDER", plans[i][0], plans[i][1], i);
            old.update(add, 10, null, "studies", "ACTIVITY", "Studies", "studies.topic", 1);
            old.update(add, 11, 10, "studies", "FOLDER", "Subjects", "studies.subjects", 0);
            old.update(add, 12, 11, "studies", "FOLDER", "Law", "studies.topic", 0);
            old.update("INSERT INTO study_topic(node_id, folder) VALUES (12, '/books/law')");
            old.update(add, 20, null, "news", "ACTIVITY", "News", "news.all", 2);
            old.update(add, 21, 20, "news", "FOLDER", "Kerala", "news.topic", 0);
            old.update("INSERT INTO news_topic(node_id, words) VALUES (21, '')");
            old.update("INSERT INTO news_source(title, url, topic_id) VALUES ('LiveLaw', 'https://www.livelaw.in/google_feeds.xml', 21), ('Mine', 'https://mine.example/feed', 21)");
            old.update("INSERT INTO module_seen(id) VALUES ('plans'), ('studies'), ('news')");
        }
        try (Database now = new Database(file)) {
            assertEquals(List.of("Daily", "Weekly", "Monthly", "Yearly", "Plan notes"),
                    now.query("SELECT title FROM node WHERE parent_id = 1 ORDER BY position, id", r -> r.getString(1)));
            assertEquals(List.of("Domains"), now.query("SELECT title FROM node WHERE id = 11", r -> r.getString(1)));
            assertEquals(List.of("/books/law"), now.query("SELECT path FROM study_folder WHERE node_id = 12", r -> r.getString(1)));
            assertEquals(List.of("Projects", "Reference", "Learning", "News"), now.query("SELECT title FROM node WHERE parent_id IS NULL ORDER BY position, id", r -> r.getString(1)));
            new Workspace(now, new DocumentStore(temp)).registerModules(ModuleRegistry.standard());
            assertEquals(1, now.query("SELECT id FROM node WHERE module = 'reference'", r -> r.getLong(1)).size());
            assertEquals(List.of("LiveLaw https://www.livelaw.in/"), now.query("SELECT title || ' ' || url FROM news_site WHERE topic_id = 21", r -> r.getString(1)));
            assertEquals(List.of("Kerala"), now.query("SELECT words FROM news_topic", r -> r.getString(1)));
        }
    }

    @Test void savingKeepsTheEncodingAndLineEndsOfAFile() throws Exception {
        Path old = temp.resolve("old.html");
        java.nio.charset.Charset windows = java.nio.charset.Charset.forName("windows-1252");
        Files.write(old, "<p>Café</p>\r\n<p>x</p>".getBytes(windows));
        String text = DocumentStore.readText(old);
        assertEquals("<p>Café</p>\r\n<p>x</p>", text);
        assertNull(DocumentStore.saveChecked(old, text.replace("\r\n", "\n"), "<p>Café ₹ अ</p>\n<p>x</p>"));
        assertEquals("<p>Café &#8377; &#2309;</p>\r\n<p>x</p>", new String(Files.readAllBytes(old), windows));
        Path note = Files.writeString(temp.resolve("note.md"), "one");
        Path kept = DocumentStore.saveChecked(note, "something else", "two");
        assertEquals("one", Files.readString(kept));
        assertTrue(kept.toString().endsWith(").md"));
    }

    @Test void virtualEntriesKeepTheirIdAndParent() throws Exception {
        Node news = named("News");
        Node a = Node.virtual(news, Node.Kind.FOLDER, "x", "folder:/a/b");
        assertEquals(a.id(), Node.virtual(news, Node.Kind.FOLDER, "y", "folder:/a/b").id());
        assertNotEquals(a.id(), Node.virtual(news, Node.Kind.FOLDER, "x", "folder:/b/a").id());
        assertEquals(news.id(), Node.virtual(a, Node.Kind.DOCUMENT, "z", "file:/z").parentId());
        assertTrue(a.isVirtual() && !news.isVirtual());
    }

    @Test void moneyIsReadAndWritten() {
        assertEquals(12500050L, Money.parse("₹ 1,25,000.50"));
        assertEquals("₹1,25,000.50", Money.format(12500050L, "₹"));
        assertEquals("USD 1,250,000", Money.format(125000000L, "USD"));
        assertEquals("$999", Money.format(99900L, "$"));
        assertNull(Money.parse("  "));
        for (String bad : List.of("-5", "1.234", "many")) assertThrows(IllegalArgumentException.class, () -> Money.parse(bad));
    }
}
