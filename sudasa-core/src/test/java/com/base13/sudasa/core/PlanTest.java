package com.base13.sudasa.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.base13.sudasa.core.PlanItem.Period;
import com.base13.sudasa.core.PlanItem.Repeat;
import com.base13.sudasa.core.PlanItem.Status;
import com.base13.sudasa.core.PlanItem.Type;

class PlanTest {

    static final LocalDate DAY = LocalDate.of(2027, 1, 13); // a Wednesday

    @TempDir Path temp;
    Database db;
    PlanService plans;

    @BeforeEach void open() throws Exception {
        db = new Database(temp.resolve("p.db"));
        plans = new PlanService(db);
    }

    @AfterEach void close() throws Exception { db.close(); }

    PlanItem now(PlanItem item) throws SQLException { return plans.find(item.id()).orElseThrow(); }

    Set<String> titles(Period period, LocalDate day, LocalDate today) throws SQLException {
        var all = plans.load();
        return all.inPeriod(period, day, today).stream().map(id -> all.get(id).title()).collect(Collectors.toSet());
    }

    @Test void newItemsCoverTheirPeriod() throws Exception {
        PlanItem year = plans.create("Y", Period.YEAR, DAY, 1L);
        assertEquals(LocalDate.of(2027, 1, 1), year.start());
        assertEquals(LocalDate.of(2027, 12, 31), year.due());
        assertEquals(Type.GOAL, year.type());
        PlanItem week = plans.create("W", Period.WEEK, DAY, null);
        assertEquals(LocalDate.of(2027, 1, 11), week.start());
        assertEquals(LocalDate.of(2027, 1, 17), week.due());
        PlanItem inside = plans.createInside(year, "P");
        assertEquals(Type.PROJECT, inside.type());
        assertEquals(1L, inside.categoryId());
        assertEquals(Period.YEAR, inside.period());
        assertEquals(year.due(), inside.due());
    }

    @Test void viewsShowTheRightItems() throws Exception {
        PlanItem goal = plans.create("Goal", Period.YEAR, DAY, null);
        plans.createInside(goal, "Inside goal");
        plans.create("Month", Period.MONTH, DAY, null);
        plans.create("Today", Period.DAY, DAY, null);
        plans.create("Late", Period.DAY, DAY.minusDays(20), null);
        plans.create("Undated", Period.DAY, null, null);
        plans.createInside(goal, "Month inside", Type.PROJECT, Period.MONTH, null);
        assertEquals(Set.of("Goal", "Inside goal"), titles(Period.YEAR, DAY, DAY));
        assertEquals(Set.of("Month", "Month inside"), titles(Period.MONTH, DAY, DAY));
        assertEquals(Set.of("Month inside"), titles(Period.MONTH, DAY.plusMonths(2), DAY));
        assertEquals(Set.of(), titles(Period.WEEK, DAY, DAY));
        assertEquals(Set.of("Today", "Late"), titles(Period.DAY, DAY, DAY));
        assertEquals(Set.of(), titles(Period.DAY, DAY.plusDays(1), DAY));
        assertEquals(Set.of(), titles(Period.YEAR, DAY.plusYears(1), DAY));
    }

    @Test void progressIsAveragedUnlessSetByTheUser() throws Exception {
        PlanItem goal = plans.create("G", Period.YEAR, DAY, null);
        PlanItem a = plans.createInside(goal, "A");
        PlanItem b = plans.createInside(goal, "B");
        PlanItem c = plans.createInside(goal, "C");
        plans.update(a.withStatus(Status.COMPLETED));
        plans.update(b.withPercent(50));
        plans.update(c.withStatus(Status.CANCELLED));
        assertEquals(75, plans.load().progress(now(goal)));
        plans.update(now(goal).withFromChildren(false).withPercent(10));
        assertEquals(10, plans.load().progress(now(goal)));
        plans.update(now(goal).withStatus(Status.COMPLETED));
        assertEquals(100, plans.load().progress(now(goal)));
    }

    @Test void changesAreValidatedAndRecorded() throws Exception {
        PlanItem item = plans.create("T", Period.DAY, DAY, null);
        assertThrows(IllegalArgumentException.class, () -> plans.update(item.withDates(DAY, DAY.minusDays(1))));
        assertThrows(IllegalArgumentException.class, () -> plans.update(item.withDates(null, null).withRepeat(Repeat.DAILY)));
        assertThrows(IllegalArgumentException.class, () -> plans.update(item.withPercent(101)));
        assertThrows(IllegalArgumentException.class, () -> plans.update(item.withTitle(" ")));
        plans.update(item.withStatus(Status.BLOCKED).withCategory(3L));
        assertEquals(List.of("Category: none → Personal › Health", "Status: Not started → Blocked", "Added"),
                plans.history(item).stream().map(PlanService.Entry::text).toList());
        plans.update(now(item));
        assertEquals(3, plans.history(item).size());
    }

    @Test void completingARepeatingItemAddsTheNextOneOnce() throws Exception {
        LocalDate end = LocalDate.of(2027, 1, 31);
        PlanItem rent = plans.create("Rent", Period.DAY, end, null);
        plans.update(rent.withRepeat(Repeat.MONTHLY));
        plans.update(plans.createInside(rent, "Receipt").withStatus(Status.COMPLETED));
        PlanItem feb = plans.update(now(rent).withStatus(Status.COMPLETED)).orElseThrow();
        assertEquals(LocalDate.of(2027, 2, 28), feb.due());
        assertEquals(feb.due(), feb.start());
        assertEquals(Status.NOT_STARTED, plans.load().children(feb.id()).getFirst().status());
        PlanItem mar = plans.update(feb.withStatus(Status.COMPLETED)).orElseThrow();
        assertEquals(LocalDate.of(2027, 3, 31), mar.due());
        plans.update(now(rent).withStatus(Status.IN_PROGRESS));
        assertTrue(plans.update(now(rent).withStatus(Status.COMPLETED)).isEmpty());

        PlanItem month = plans.create("Budget", Period.MONTH, LocalDate.of(2027, 2, 3), null);
        plans.update(month.withRepeat(Repeat.MONTHLY));
        PlanItem next = plans.update(now(month).withStatus(Status.COMPLETED)).orElseThrow();
        assertEquals(LocalDate.of(2027, 3, 1), next.start());
        assertEquals(LocalDate.of(2027, 3, 31), next.due());
    }

    @Test void moveDeleteAndRestore() throws Exception {
        PlanItem a = plans.create("A", Period.YEAR, DAY, null);
        PlanItem b = plans.createInside(a, "B");
        PlanItem c = plans.createInside(b, "C");
        assertThrows(IllegalArgumentException.class, () -> plans.move(a, c));
        plans.move(c, a);
        assertEquals(a.id(), now(c).parentId());
        plans.delete(b);
        plans.delete(a);
        assertEquals(List.of("A", "B"), plans.deleted().stream().map(PlanItem::title).toList());
        assertThrows(IllegalArgumentException.class, () -> plans.restore(b));
        plans.restore(a);
        now(c);
        assertTrue(plans.find(b.id()).isEmpty());
    }

    @Test void commentsAndSearch() throws Exception {
        PlanItem item = plans.create("Passport", Period.DAY, DAY, null);
        plans.addComment(item, "Call the Kochi office");
        assertThrows(IllegalArgumentException.class, () -> plans.addComment(item, " "));
        assertEquals("Call the Kochi office", plans.search("passport kochi", 9).getFirst().excerpt());
        plans.deleteComment(plans.comments(item).getFirst());
        assertTrue(plans.search("kochi", 9).isEmpty());
    }

    @Test void categories() throws Exception {
        var work = plans.categories().stream().filter(c -> c.path().equals("Work")).findFirst().orElseThrow();
        plans.addCategory(work, "Clients");
        assertThrows(IllegalArgumentException.class, () -> plans.addCategory(work, "clients"));
        var clients = plans.categories().stream().filter(c -> c.path().equals("Work › Clients")).findFirst().orElseThrow();
        PlanItem item = plans.create("X", Period.DAY, DAY, clients.id());
        plans.renameCategory(clients, "Customers");
        plans.deleteCategory(clients);
        assertEquals(work.id(), now(item).categoryId());
        plans.deleteCategory(work);
        assertNull(now(item).categoryId());
        assertTrue(plans.categories().stream().noneMatch(c -> c.path().startsWith("Work")));
    }

    @Test void aPlannedItemEndsWithItsPeriod() {
        PlanItem item = new PlanItem(1, null, Type.TASK, Period.WEEK, "x", "", null, DAY, DAY.plusDays(4),
                PlanItem.Priority.LOW, Status.NOT_STARTED, 0, true, Repeat.NONE, null, PlanItem.Details.NONE);
        assertEquals(List.of(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28)), List.of(item.plannedFor(Period.MONTH, LocalDate.of(2027, 2, 9)).start(), item.plannedFor(Period.MONTH, LocalDate.of(2027, 2, 9)).due()));
        assertEquals(LocalDate.of(2027, 1, 17), item.withPeriod(Period.WEEK).startingOn(DAY).due());
    }

    /** Data from the first version gets the plan pages on its existing folders. */
    @Test void firstVersionDataIsUpgraded() throws Exception {
        Path file = temp.resolve("v1.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + file); var s = c.createStatement()) {
            s.execute("CREATE TABLE node (id INTEGER PRIMARY KEY AUTOINCREMENT, parent_id INTEGER, module TEXT NOT NULL, kind TEXT NOT NULL, "
                    + "title TEXT NOT NULL, file TEXT, position INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER)");
            s.execute("CREATE TABLE module_seen (id TEXT PRIMARY KEY)");
            s.execute("INSERT INTO module_seen VALUES ('plans')");
            s.execute("INSERT INTO node VALUES (1,NULL,'plans','ACTIVITY','Plans',NULL,0,0,0,NULL),(2,1,'plans','FOLDER','Annual',NULL,0,0,0,NULL),"
                    + "(3,1,'plans','FOLDER','My own',NULL,1,0,0,NULL)");
            s.execute("PRAGMA user_version = 1");
        }
        try (Database old = new Database(file)) {
            Workspace ws = new Workspace(old, new DocumentStore(temp));
            assertEquals("plans.all", ws.find(1).orElseThrow().view());
            assertEquals("plans.year", ws.find(2).orElseThrow().view());
            assertNull(ws.find(3).orElseThrow().view());
        }
    }

    private static String lines(java.util.List<PlanService.Row> rows, int depth) {
        StringBuilder text = new StringBuilder();
        for (var r : rows) text.append(" ".repeat(depth)).append(r.heading() != null ? "[" + r.heading() + "]" : r.item().title()).append(r.context() ? "*" : "").append('\n').append(lines(r.rows(), depth + 1));
        return text.toString();
    }

    @Test void itemsAreGrouped() throws Exception {
        PlanItem goal = plans.create("Goal", Type.GOAL, Period.YEAR, DAY, 1L);
        PlanItem project = plans.createInside(goal, "Project", Type.PROJECT, Period.MONTH, DAY);
        PlanItem task = plans.createInside(project, "Task", Type.TASK, Period.DAY, DAY);
        plans.update(task.withCategory(3L));
        plans.create("Loose", Type.TASK, Period.DAY, DAY, null);
        var all = plans.load();
        var day = all.inPeriod(Period.DAY, DAY, DAY).stream().map(all::get).sorted(PlanService.ORDER).toList();
        var every = java.util.stream.StreamSupport.stream(all.all().spliterator(), false).sorted(java.util.Comparator.comparing(PlanItem::id)).toList();
        var c = plans.categories();
        assertEquals("Task\nLoose\n", lines(all.arrange(day, PlanService.GroupBy.NOTHING, c), 0));
        assertEquals("Goal*\n Task\n[No goal]\n Loose\n", lines(all.arrange(day, PlanService.GroupBy.GOAL, c), 0));
        assertEquals("Project*\n Task\n[No project]\n Loose\n", lines(all.arrange(day, PlanService.GroupBy.PROJECT, c), 0));
        assertEquals("Project\n Task\n[No project]\n Goal\n Loose\n", lines(all.arrange(every, PlanService.GroupBy.PROJECT, c), 0));
        assertEquals("[Personal]\n Goal\n  Project\n[Personal › Health]\n Task\n[No category]\n Loose\n", lines(all.arrange(every, PlanService.GroupBy.CATEGORY, c), 0));
        assertEquals("[Goal]\n Goal\n[Project]\n Project\n[Task]\n Task\n Loose\n", lines(all.arrange(every, PlanService.GroupBy.TYPE, c), 0));
    }

    PlanItem item(PlanItem parent, Type type, String title) throws SQLException { return plans.createInside(parent, title, type, Period.DAY, null); }

    PlanItem details(PlanItem item, java.util.function.UnaryOperator<PlanItem.Details> edit) throws SQLException {
        plans.update(now(item).withDetails(edit.apply(now(item).details())));
        return now(item);
    }

    @Test void aTaskLinkedToAGoalCountsInTheGoalAndOnlyOnceInTheProject() throws Exception {
        PlanItem project = plans.create("House", Type.PROJECT, Period.YEAR, DAY, null);
        PlanItem goal = item(project, Type.GOAL, "Roof");
        PlanItem linked = details(item(project, Type.TASK, "Tiles"), d -> d.withGoal(goal.id()).withEstimated(10000L).withActual(12000L));
        PlanItem free = details(item(project, Type.TASK, "Paint"), d -> d.withEstimated(5000L));
        plans.update(linked.withStatus(Status.COMPLETED));
        var all = plans.load();
        assertEquals(100, all.progress(all.get(goal.id())));
        assertEquals(50, all.progress(all.get(project.id())));
        assertEquals(15000L, all.expense(all.get(project.id()), false));
        assertEquals(12000L, all.expense(all.get(project.id()), true));
        assertEquals(goal.id(), all.goal(all.get(linked.id())).id());
        var rows = all.arrange(List.of(all.get(linked.id()), all.get(free.id())), PlanService.GroupBy.GOAL, List.of());
        assertEquals(List.of("Roof", "No goal"), rows.stream().map(r -> r.item() != null ? r.item().title() : r.heading()).toList());
        assertEquals("Tiles", rows.getFirst().rows().getFirst().item().title());

        details(project, d -> d.withEstimated(99900L));
        all = plans.load();
        assertEquals(99900L, all.expense(all.get(project.id()), false));
        assertEquals(15000L, all.expenseInside(all.get(project.id()), false));
        var report = all.report(all.get(project.id()), DAY);
        assertEquals(List.of(2, 1, 0, 50), List.of(report.tasks(), report.done(), report.overdue(), report.progress()));

        // Without its goal, the task counts in the project again.
        plans.delete(goal);
        assertEquals(50, plans.load().progress(now(project)));
    }

    @Test void linksStayWithinOneProject() throws Exception {
        PlanItem a = plans.create("A", Type.PROJECT, Period.YEAR, DAY, null);
        PlanItem b = plans.create("B", Type.PROJECT, Period.YEAR, DAY, null);
        PlanItem goal = item(a, Type.GOAL, "G");
        PlanItem task = item(a, Type.TASK, "T");
        var contact = plans.save(new PlanService.Contact(0, a.id(), "Asha", "Client", "98450", "asha@example.com", ""));
        details(task, d -> d.withGoal(goal.id()).withContact(contact.id()));
        PlanItem other = item(b, Type.TASK, "O");
        assertThrows(IllegalArgumentException.class, () -> details(other, d -> d.withGoal(goal.id())));
        assertThrows(IllegalArgumentException.class, () -> details(other, d -> d.withContact(contact.id())));
        plans.move(now(task), b);
        assertEquals(PlanItem.Details.NONE, now(task).details());
        details(item(a, Type.TASK, "T2"), d -> d.withContact(contact.id()));
        plans.delete(contact);
        assertTrue(plans.load().inProject(a.id()).stream().allMatch(i -> i.details().contactId() == null));
        assertThrows(IllegalArgumentException.class, () -> plans.save(new PlanService.Contact(0, a.id(), "X", "", "", "not a mail", "")));
    }

    @Test void aSubTaskAlwaysBelongsToATask() throws Exception {
        PlanItem project = plans.create("P", Type.PROJECT, Period.YEAR, DAY, null);
        assertThrows(IllegalArgumentException.class, () -> item(project, Type.SUBTASK, "S"));
        assertThrows(IllegalArgumentException.class, () -> plans.create("S", Type.SUBTASK, Period.DAY, DAY, null));
        PlanItem task = item(project, Type.TASK, "T");
        PlanItem sub = item(task, Type.SUBTASK, "S");
        assertThrows(IllegalArgumentException.class, () -> plans.move(sub, project));
        assertThrows(IllegalArgumentException.class, () -> plans.update(now(task).withType(Type.MILESTONE)));
        assertThrows(IllegalArgumentException.class, () -> plans.update(item(project, Type.TASK, "U").withType(Type.SUBTASK)));
        assertEquals(2, plans.load().inProject(project.id()).stream().filter(i -> !i.title().equals("U")).count());
    }

    @Test void codesAreUniqueAndListsCanBeChanged() throws Exception {
        PlanItem a = details(plans.create("A", Type.PROJECT, Period.YEAR, DAY, null), d -> d.withCode("LLB-1").withProjectType("Client"));
        PlanItem b = plans.create("B", Type.PROJECT, Period.YEAR, DAY, null);
        assertThrows(IllegalArgumentException.class, () -> details(b, d -> d.withCode("llb-1")));
        assertEquals(a.id(), plans.search("llb-1", 5).getFirst().item().id());
        plans.renameOption(PlanService.Option.PROJECT, "Client", "Customer");
        assertEquals("Customer", now(a).details().projectType());
        assertThrows(IllegalArgumentException.class, () -> plans.addOption(PlanService.Option.PROJECT, "customer"));
        PlanItem alone = plans.create("Alone", Type.TASK, Period.DAY, DAY, null);
        item(a, Type.TASK, "Inside");
        assertEquals(List.of(alone.id()), plans.load().withoutProject().stream().map(PlanItem::id).toList());
    }
}
