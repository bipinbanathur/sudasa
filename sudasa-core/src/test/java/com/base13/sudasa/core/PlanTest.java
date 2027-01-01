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
        assertNull(inside.due());
    }

    @Test void viewsShowTheRightItems() throws Exception {
        PlanItem goal = plans.create("Goal", Period.YEAR, DAY, null);
        plans.createInside(goal, "Inside goal");
        plans.create("Month", Period.MONTH, DAY, null);
        plans.create("Today", Period.DAY, DAY, null);
        plans.create("Late", Period.DAY, DAY.minusDays(20), null);
        plans.create("Undated", Period.DAY, null, null);
        assertEquals(Set.of("Goal", "Inside goal", "Month"), titles(Period.YEAR, DAY, DAY));
        assertEquals(Set.of("Month"), titles(Period.MONTH, DAY, DAY));
        assertEquals(Set.of("Today"), titles(Period.WEEK, DAY, DAY.plusDays(30)));
        assertEquals(Set.of("Today", "Late"), titles(Period.DAY, DAY, DAY));
        assertEquals(Set.of(), titles(Period.DAY, DAY.plusDays(1), DAY));
        assertEquals(Set.of("Goal", "Inside goal"), titles(Period.DAY, LocalDate.of(2027, 12, 31), DAY));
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

    @Test void rescheduleKeepsTheLength() {
        PlanItem item = new PlanItem(1, null, Type.TASK, Period.WEEK, "x", "", null, DAY, DAY.plusDays(4),
                PlanItem.Priority.LOW, Status.NOT_STARTED, 0, true, Repeat.NONE, null);
        assertEquals(DAY.plusDays(6), item.rescheduled(DAY.plusDays(10)).start());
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
}
