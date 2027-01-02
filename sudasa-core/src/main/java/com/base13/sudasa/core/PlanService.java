package com.base13.sudasa.core;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import com.base13.sudasa.core.PlanItem.Period;
import com.base13.sudasa.core.PlanItem.Priority;
import com.base13.sudasa.core.PlanItem.Repeat;
import com.base13.sudasa.core.PlanItem.Status;
import com.base13.sudasa.core.PlanItem.Type;

/** Plans: storing them, choosing what each view shows, and working out progress. */
public final class PlanService {

    public record Category(long id, Long parentId, String name, String path) {
        @Override public String toString() { return path; }
    }
    public record Entry(long id, String text, Instant at) { }
    public record Hit(PlanItem item, String excerpt) { }
    /** One line of the overview. Tasks include milestones and sub tasks, without cancelled ones. */
    public record Report(PlanItem project, int tasks, int done, int overdue, int progress, Long estimated, Long actual) { }
    /** Someone who has to do with a project. The id is 0 until it is stored. */
    public record Contact(long id, long projectId, String name, String type, String phone, String mail, String note) {
        @Override public String toString() { return type.isBlank() ? name : name + " (" + type + ")"; }
    }
    /** Lists the user can extend in Settings. */
    public enum Option { PROJECT, CONTACT }
    public enum GroupBy {
        NOTHING("In order"), CATEGORY("By category"), GOAL("By goal"), PROJECT("By project"), TYPE("By type"), STATUS("By status"), PRIORITY("By priority");
        private final String label;
        GroupBy(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }
    /** One line: an item, or only a heading. {@code context} marks an item shown because of what is inside it. */
    public record Row(PlanItem item, String heading, boolean context, List<Row> rows) {
        static Row heading(String text) { return new Row(null, text, false, new ArrayList<>()); }
    }

    /** All items at one moment, with the calculations that need the whole set. */
    public static final class Snapshot {
        private final Map<Long, PlanItem> items = new HashMap<>();
        private final Map<Long, List<PlanItem>> children = new HashMap<>();
        /** What an item counts towards: its goal if it is linked to one, otherwise the item above it. */
        private final Map<Long, Long> owners = new HashMap<>();
        private final Map<Long, List<PlanItem>> parts = new HashMap<>();

        Snapshot(List<PlanItem> all) {
            for (PlanItem i : all) items.put(i.id(), i);
            for (PlanItem i : all) {
                if (i.parentId() != null) children.computeIfAbsent(i.parentId(), k -> new ArrayList<>()).add(i);
                owners.put(i.id(), i.parentId());
            }
            for (PlanItem i : all) {
                PlanItem goal = linkedGoal(i);
                if (goal == null || goal.status() == Status.CANCELLED) continue;
                Long up = goal.id();
                while (up != null && up != i.id()) up = owners.get(up);
                // A goal inside this item can't also be what the item counts towards.
                if (up == null) owners.put(i.id(), goal.id());
            }
            for (PlanItem i : all) if (owners.get(i.id()) != null) parts.computeIfAbsent(owners.get(i.id()), k -> new ArrayList<>()).add(i);
        }

        private PlanItem linkedGoal(PlanItem item) {
            PlanItem goal = item.details().goalId() == null ? null : items.get(item.details().goalId());
            return goal != null && goal.type() == Type.GOAL ? goal : null;
        }

        /** What makes up an item: the items inside it, except those linked to a goal, which count there. */
        public List<PlanItem> parts(long id) { return parts.getOrDefault(id, List.of()); }

        /** The goal the item is linked to, or the closest one above it. Null when there is none. */
        public PlanItem goal(PlanItem item) { return item.type() == Type.GOAL ? item : linkedGoal(item) != null ? linkedGoal(item) : closest(item, Type.GOAL); }

        /** The project an item belongs to, itself included, or null. */
        public PlanItem project(PlanItem item) { return closest(item, Type.PROJECT); }

        /** Everything that belongs to a project, without the project itself and without projects inside it. */
        public List<PlanItem> inProject(long project) {
            return items.values().stream().filter(i -> i.id() != project && project(i) != null && project(i).id() == project).sorted(ORDER).toList();
        }

        public List<PlanItem> projects() { return items.values().stream().filter(i -> i.type() == Type.PROJECT).sorted(Comparator.comparing(PlanItem::title, String.CASE_INSENSITIVE_ORDER)).toList(); }

        /** Items that belong to no project. */
        public List<PlanItem> withoutProject() { return items.values().stream().filter(i -> project(i) == null).sorted(ORDER).toList(); }

        /** The amount given for the item itself, otherwise what its parts add up to. Null when nothing was given. */
        public Long expense(PlanItem item, boolean actual) {
            Long own = actual ? item.details().actual() : item.details().estimated();
            return own != null ? own : expenseInside(item, actual);
        }

        /** What the parts add up to, or null. Money spent on something cancelled is still spent, but it is no longer expected. */
        public Long expenseInside(PlanItem item, boolean actual) {
            Long sum = null;
            for (PlanItem p : parts(item.id())) {
                Long e = actual || p.status() != Status.CANCELLED ? expense(p, actual) : null;
                if (e != null) sum = (sum == null ? 0 : sum) + e;
            }
            return sum;
        }

        public Report report(PlanItem project, LocalDate today) {
            List<PlanItem> all = inProject(project.id()).stream().filter(i -> i.status() != Status.CANCELLED).toList();
            List<PlanItem> tasks = all.stream().filter(i -> i.type() != Type.GOAL).toList();
            return new Report(project, tasks.size(), (int) tasks.stream().filter(i -> i.status() == Status.COMPLETED).count(),
                    (int) all.stream().filter(i -> i.overdue(today)).count() + (project.overdue(today) ? 1 : 0),
                    progress(project), expense(project, false), expense(project, true));
        }

        public Iterable<PlanItem> all() { return items.values(); }
        public PlanItem get(long id) { return items.get(id); }
        public List<PlanItem> children(long id) { return children.getOrDefault(id, List.of()); }

        /** True when the percentage comes from the items inside. Cancelled ones don't count. */
        public boolean calculated(PlanItem item) {
            return item.fromChildren() && parts(item.id()).stream().anyMatch(c -> c.status() != Status.CANCELLED);
        }

        /** Completed is always 100. Otherwise the average of the items inside, or the user's own figure. */
        public int progress(PlanItem item) {
            return (int) Math.round(exact(item));
        }

        private double exact(PlanItem item) {
            if (item.status() == Status.COMPLETED) return 100;
            if (!calculated(item)) return item.percent();
            return parts(item.id()).stream().filter(c -> c.status() != Status.CANCELLED).mapToDouble(this::exact).average().orElse(0);
        }

        /** The item's dates, or those of the closest dated item above it. Null when there are none. */
        private PlanItem dated(PlanItem item) {
            PlanItem i = item;
            while (i != null && i.start() == null && i.due() == null) i = i.parentId() == null ? null : items.get(i.parentId());
            return i;
        }

        /**
         * What a daily, weekly, monthly or yearly plan shows: only items that belong to that kind of plan and overlap the
         * chosen day, week, month or year. The one that holds today also shows its own overdue items.
         * An item without dates inside a dated one counts for the whole time of that one.
         */
        public Set<Long> inPeriod(Period period, LocalDate day, LocalDate today) {
            LocalDate first = period.first(day);
            LocalDate last = period.last(day);
            boolean current = !today.isBefore(first) && !today.isAfter(last);
            Set<Long> shown = new HashSet<>();
            for (PlanItem i : items.values()) {
                if (i.period() != period) continue;
                PlanItem d = dated(i);
                if (d == null) continue;
                LocalDate from = d.start() != null ? d.start() : d.due();
                LocalDate to = d.due() != null ? d.due() : d.start();
                if (!from.isAfter(last) && !to.isBefore(first) || current && i.overdue(today)) shown.add(i.id());
            }
            return shown;
        }

        /** The closest item of a type at or above this one, or null. */
        private PlanItem closest(PlanItem item, Type type) {
            PlanItem i = item;
            while (i != null && i.type() != type) i = i.parentId() == null ? null : items.get(i.parentId());
            return i;
        }

        /**
         * Lays out the items in groups. An item stays inside the item above it when both are in the same group.
         * Goals and projects that hold shown items appear as headings even if they belong to another plan.
         */
        public List<Row> arrange(List<PlanItem> shown, GroupBy by, List<Category> categories) {
            Type type = by == GroupBy.GOAL ? Type.GOAL : by == GroupBy.PROJECT ? Type.PROJECT : null;
            Map<Long, Row> rows = new LinkedHashMap<>();
            for (PlanItem i : shown) rows.put(i.id(), new Row(i, null, false, new ArrayList<>()));
            if (type != null) {
                for (PlanItem i : shown) {
                    PlanItem top = type == Type.GOAL ? goal(i) : closest(i, type);
                    if (top != null) rows.computeIfAbsent(top.id(), k -> new Row(top, null, true, new ArrayList<>()));
                }
            }
            List<Row> result = new ArrayList<>();
            Map<String, Row> headings = new HashMap<>();
            if (by == GroupBy.NOTHING || type != null) {
                for (Row r : rows.values()) {
                    boolean top = type != null && r.item().type() == type;
                    Long parent = nearestParent(r.item(), top ? rows.values().stream().filter(x -> x.item().type() == type).map(x -> x.item().id()).collect(java.util.stream.Collectors.toSet()) : rows.keySet());
                    PlanItem goal = by == GroupBy.GOAL && !top ? linkedGoal(r.item()) : null;
                    if (goal != null && (parent == null || goal(items.get(parent)) != goal)) rows.get(goal.id()).rows().add(r);
                    else if (parent != null) rows.get(parent).rows().add(r);
                    else if (type == null || top) result.add(r);
                    else headings.computeIfAbsent("No " + type.toString().toLowerCase(Locale.ROOT), Row::heading).rows().add(r);
                }
                result.addAll(headings.values());
                return result;
            }
            java.util.function.Function<PlanItem, String> group = switch (by) {
                case CATEGORY -> i -> categories.stream().filter(c -> i.categoryId() != null && c.id() == i.categoryId()).map(Category::path).findFirst().orElse("No category");
                case TYPE -> i -> i.type().toString();
                case STATUS -> i -> i.status().toString();
                default -> i -> i.priority() + " priority";
            };
            List<String> order = new ArrayList<>();
            categories.forEach(c -> order.add(c.path()));
            order.add("No category");
            for (Type t : Type.values()) order.add(t.toString());
            for (Status s : Status.values()) order.add(s.toString());
            for (Priority p : Priority.values()) order.add(p + " priority");
            for (Row r : rows.values()) {
                Long parent = nearestParent(r.item(), rows.keySet());
                String name = group.apply(r.item());
                if (parent != null && group.apply(items.get(parent)).equals(name)) rows.get(parent).rows().add(r);
                else headings.computeIfAbsent(name, Row::heading).rows().add(r);
            }
            headings.values().stream().sorted(Comparator.comparingInt(r -> order.indexOf(r.heading()))).forEach(result::add);
            return result;
        }

        /** The closest item above this one that is in the set, or null. */
        public Long nearestParent(PlanItem item, Set<Long> within) {
            for (Long p = item.parentId(); p != null; ) {
                if (within.contains(p)) return p;
                PlanItem parent = items.get(p);
                p = parent == null ? null : parent.parentId();
            }
            return null;
        }
    }

    /** Earliest due first, then by priority, then in the order they were added. */
    public static final Comparator<PlanItem> ORDER = Comparator
            .comparing((PlanItem i) -> i.status().open() ? 0 : 1)
            .thenComparing(PlanItem::due, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(PlanItem::priority).thenComparing(PlanItem::id);

    private static final String COLUMNS = "id, parent_id, type, period, title, description, category_id, start_date, due_date, "
            + "priority, status, percent, from_children, repeat, notes_node, code, project_type, goal_id, contact_id, estimated, actual";
    private static final String SUBTREE = "WITH RECURSIVE sub(id) AS (SELECT ? UNION SELECT i.id FROM plan_item i JOIN sub ON i.parent_id = sub.id) ";

    private final Database db;

    public PlanService(Database db) { this.db = db; }

    public Snapshot load() throws SQLException {
        return new Snapshot(db.query("SELECT " + COLUMNS + " FROM plan_item WHERE deleted_at IS NULL", PlanService::map));
    }

    public Optional<PlanItem> find(long id) throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM plan_item WHERE id = ? AND deleted_at IS NULL", PlanService::map, id).stream().findFirst();
    }

    /** Adds an item planned for the whole of the period that holds {@code day}, or without dates when day is null. */
    public PlanItem create(String title, Type type, Period period, LocalDate day, Long categoryId) throws SQLException {
        LocalDate from = day == null ? null : period.first(day);
        LocalDate to = day == null ? null : period.last(day);
        return insert(null, type, period, title, categoryId, from, to);
    }

    public PlanItem create(String title, Period period, LocalDate day, Long categoryId) throws SQLException {
        return create(title, period.usualType(), period, day, categoryId);
    }

    /** Adds a project with what is known at the start. Nothing is added when something is not right. */
    public PlanItem createProject(String title, String code, String projectType, Long categoryId, LocalDate start, LocalDate target, Long estimated) throws SQLException {
        return db.transaction(() -> {
            PlanItem made = insert(null, Type.PROJECT, Period.YEAR, title, categoryId, start, target);
            update(made.withDetails(new PlanItem.Details(code.strip(), projectType, null, null, estimated, null)));
            if (start != null && target != null && start.isAfter(target)) throw new IllegalArgumentException("The start date must not be after the target date.");
            return find(made.id()).orElseThrow();
        });
    }

    /** Adds an item inside another, in the plan for the period that holds {@code day}. It takes the category. */
    public PlanItem createInside(PlanItem parent, String title, Type type, Period period, LocalDate day) throws SQLException {
        return insert(parent.id(), type, period, title, parent.categoryId(), day == null ? null : period.first(day), day == null ? null : period.last(day));
    }

    /** Adds what is usual inside an item, in the same plan as that item and for the same time. */
    public PlanItem createInside(PlanItem parent, String title) throws SQLException {
        return insert(parent.id(), parent.type().child(), parent.period(), title, parent.categoryId(), parent.start(), parent.due());
    }

    private PlanItem insert(Long parent, Type type, Period period, String title, Long category, LocalDate from, LocalDate to) throws SQLException {
        String name = Workspace.clean(title);
        return db.transaction(() -> {
            requireTask(type, parent);
            long now = now();
            long id = db.insert("INSERT INTO plan_item(parent_id, type, period, title, category_id, start_date, due_date, priority, status, created_at, updated_at) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?)", parent, type.name(), period.name(), name, category, text(from), text(to),
                    Priority.MEDIUM.name(), Status.NOT_STARTED.name(), now, now);
            log(id, "Added");
            return find(id).orElseThrow();
        });
    }

    /**
     * Stores the changed item and records what changed. Completing a repeating item adds the next one, which is returned.
     */
    public Optional<PlanItem> update(PlanItem changed) throws SQLException {
        String title = Workspace.clean(changed.title());
        if (changed.start() != null && changed.due() != null && changed.start().isAfter(changed.due())) {
            throw new IllegalArgumentException("The start date must not be after the due date.");
        }
        if (changed.repeat() != Repeat.NONE && changed.due() == null) {
            throw new IllegalArgumentException("A repeating item needs a due date.");
        }
        if (changed.percent() < 0 || changed.percent() > 100) throw new IllegalArgumentException("Progress must be between 0 and 100.");
        return db.transaction(() -> {
            PlanItem old = find(changed.id()).orElseThrow(() -> new IllegalArgumentException("This item was deleted."));
            PlanItem.Details d = changed.details();
            if (old.type() != changed.type()) {
                requireTask(changed.type(), old.parentId());
                if (!changed.type().holdsSubtasks() && !db.query("SELECT 1 FROM plan_item WHERE parent_id = ? AND type = 'SUBTASK' AND deleted_at IS NULL", r -> 1, old.id()).isEmpty()) {
                    throw new IllegalArgumentException("This has sub tasks inside, so it has to stay a task.");
                }
            }
            if (!d.equals(old.details())) check(changed);
            boolean completed = changed.status() == Status.COMPLETED && old.status() != Status.COMPLETED;
            boolean next = completed && changed.repeat() != Repeat.NONE;
            db.update("UPDATE plan_item SET type = ?, period = ?, title = ?, description = ?, category_id = ?, start_date = ?, due_date = ?, "
                    + "priority = ?, status = ?, percent = ?, from_children = ?, repeat = ?, code = ?, project_type = ?, goal_id = ?, contact_id = ?, estimated = ?, actual = ?, updated_at = ? WHERE id = ?",
                    changed.type().name(), changed.period().name(), title, changed.description(), changed.categoryId(),
                    text(changed.start()), text(changed.due()), changed.priority().name(), changed.status().name(),
                    changed.percent(), changed.fromChildren() ? 1 : 0, changed.repeat().name(),
                    d.code().strip(), d.projectType(), d.goalId(), d.contactId(), d.estimated(), d.actual(), now(), changed.id());
            if (!Objects.equals(old.due(), changed.due()) || old.repeat() != changed.repeat()) {
                db.update("UPDATE plan_item SET repeat_day = ? WHERE id = ?",
                        changed.due() == null ? null : changed.due().getDayOfMonth(), changed.id());
            }
            logChange(old.id(), "Name", old.title(), title);
            logChange(old.id(), "Status", old.status(), changed.status());
            logChange(old.id(), "Progress", old.percent() + "%", changed.percent() + "%");
            logChange(old.id(), "Start date", old.start(), changed.start());
            logChange(old.id(), "Due date", old.due(), changed.due());
            logChange(old.id(), "Priority", old.priority(), changed.priority());
            logChange(old.id(), "Type", old.type(), changed.type());
            logChange(old.id(), "Plan", old.period().plan(), changed.period().plan());
            logChange(old.id(), "Code", old.details().code(), d.code());
            logChange(old.id(), "Project type", old.details().projectType(), d.projectType());
            logChange(old.id(), "Estimated expense", money(old.details().estimated()), money(d.estimated()));
            logChange(old.id(), "Actual expense", money(old.details().actual()), money(d.actual()));
            if (!Objects.equals(old.details().goalId(), d.goalId())) {
                log(old.id(), d.goalId() == null ? "No longer linked to a goal" : "Linked to the goal " + find(d.goalId()).orElseThrow().title());
            }
            if (!Objects.equals(old.details().contactId(), d.contactId())) log(old.id(), "Contact changed");
            logChange(old.id(), "Repeat", old.repeat(), changed.repeat());
            logChange(old.id(), "Category", categoryPath(old.categoryId()), categoryPath(changed.categoryId()));
            if (!old.description().equals(changed.description())) log(old.id(), "Description changed");
            return next ? Optional.of(repeatNext(changed)) : Optional.<PlanItem>empty();
        });
    }

    private static String money(Long amount) { return amount == null ? null : Money.format(amount, ""); }

    private void requireTask(Type type, Long parent) throws SQLException {
        if (type != Type.SUBTASK) return;
        if (parent == null || find(parent).filter(p -> p.type().holdsSubtasks()).isEmpty()) {
            throw new IllegalArgumentException("A sub task belongs to a task. Choose its task first.");
        }
    }

    private void check(PlanItem item) throws SQLException {
        PlanItem.Details d = item.details();
        if (!d.code().isBlank() && !db.query("SELECT 1 FROM plan_item WHERE code = ? COLLATE NOCASE AND id <> ? AND deleted_at IS NULL", r -> 1, d.code().strip(), item.id()).isEmpty()) {
            throw new IllegalArgumentException("Another project already has the code " + d.code().strip() + ".");
        }
        if (d.estimated() != null && d.estimated() < 0 || d.actual() != null && d.actual() < 0) throw new IllegalArgumentException("An expense can't be less than zero.");
        if (d.goalId() == null && d.contactId() == null) return;
        Snapshot all = load();
        PlanItem project = all.project(all.get(item.id()));
        PlanItem goal = d.goalId() == null ? null : all.get(d.goalId());
        if (d.goalId() != null && (goal == null || goal.type() != Type.GOAL || project == null || all.project(goal) != project)) {
            throw new IllegalArgumentException("Choose a goal of the same project.");
        }
        if (d.contactId() != null && (project == null || contacts(project).stream().noneMatch(c -> c.id() == d.contactId()))) {
            throw new IllegalArgumentException("Choose a contact of the same project.");
        }
    }

    /** Copies a completed repeating item to its next date. The copy carries the repetition from here on. */
    private PlanItem repeatNext(PlanItem done) throws SQLException {
        Integer stored = db.query("SELECT repeat_day FROM plan_item WHERE id = ?", r -> r.getInt(1), done.id()).getFirst();
        int day = stored == 0 ? done.due().getDayOfMonth() : stored;
        LocalDate due = switch (done.repeat()) {
            case DAILY -> done.due().plusDays(1);
            case WEEKLY -> done.due().plusWeeks(1);
            case MONTHLY -> onDay(YearMonth.from(done.due()).plusMonths(1), day);
            case YEARLY -> onDay(YearMonth.from(done.due()).plusYears(1), day);
            case NONE -> throw new IllegalStateException();
        };
        long id = copy(done, done.parentId(), due.toEpochDay() - done.due().toEpochDay(), load());
        boolean wholePeriod = done.start() != null && done.start().equals(done.period().first(done.due()))
                && done.due().equals(done.period().last(done.due()));
        LocalDate start = done.start() == null ? null
                : wholePeriod ? done.period().first(due) : done.start().plusDays(due.toEpochDay() - done.due().toEpochDay());
        LocalDate end = wholePeriod ? done.period().last(due) : due;
        db.update("UPDATE plan_item SET start_date = ?, due_date = ?, repeat = ?, repeat_day = ? WHERE id = ?",
                text(start), text(end), done.repeat().name(), day, id);
        db.update("UPDATE plan_item SET repeat = 'NONE' WHERE id = ?", done.id());
        log(done.id(), "Next one added for " + end);
        return find(id).orElseThrow();
    }

    private static LocalDate onDay(YearMonth month, int day) { return month.atDay(Math.min(day, month.lengthOfMonth())); }

    private long copy(PlanItem item, Long parent, long shift, Snapshot all) throws SQLException {
        long now = now();
        long id = db.insert("INSERT INTO plan_item(parent_id, type, period, title, description, category_id, start_date, due_date, priority, status, from_children, goal_id, contact_id, estimated, created_at, updated_at) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", parent, item.type().name(), item.period().name(), item.title(), item.description(),
                item.categoryId(), text(item.start() == null ? null : item.start().plusDays(shift)),
                text(item.due() == null ? null : item.due().plusDays(shift)), item.priority().name(), Status.NOT_STARTED.name(),
                item.fromChildren() ? 1 : 0, item.details().goalId(), item.details().contactId(), item.details().estimated(), now, now);
        log(id, "Added as the next repeat");
        for (PlanItem child : all.children(item.id())) {
            if (child.status() != Status.CANCELLED) copy(child, id, shift, all);
        }
        return id;
    }

    /** Puts an item inside another, or at the top when newParent is null. */
    public void move(PlanItem item, PlanItem newParent) throws SQLException {
        db.transaction(() -> {
            if (newParent != null && !db.query(SUBTREE + "SELECT 1 FROM sub WHERE id = ?", r -> 1, item.id(), newParent.id()).isEmpty()) {
                throw new IllegalArgumentException("An item can't be moved into itself.");
            }
            requireTask(item.type(), newParent == null ? null : newParent.id());
            PlanItem before = load().project(find(item.id()).orElseThrow());
            db.update("UPDATE plan_item SET parent_id = ?, updated_at = ? WHERE id = ?", newParent == null ? null : newParent.id(), now(), item.id());
            PlanItem after = load().project(find(item.id()).orElseThrow());
            if (item.type() != Type.PROJECT && !Objects.equals(before == null ? null : before.id(), after == null ? null : after.id())) {
                // Goals and contacts belong to a project, so the links to the earlier one end.
                db.update(SUBTREE + "UPDATE plan_item SET contact_id = NULL, goal_id = CASE WHEN goal_id IN (SELECT id FROM sub) THEN goal_id END WHERE id IN (SELECT id FROM sub)", item.id());
            }
            log(item.id(), newParent == null ? "Moved to the top level" : "Moved into " + newParent.title());
            return null;
        });
    }

    public void delete(PlanItem item) throws SQLException {
        db.transaction(() -> {
            long stamp = Math.max(now(), db.query("SELECT COALESCE(MAX(deleted_at), 0) + 1 FROM plan_item", r -> r.getLong(1)).getFirst());
            return db.update(SUBTREE + "UPDATE plan_item SET deleted_at = ? WHERE deleted_at IS NULL AND id IN (SELECT id FROM sub)", item.id(), stamp);
        });
    }

    public List<PlanItem> deleted() throws SQLException {
        return db.query("SELECT " + COLUMNS + " FROM plan_item i WHERE deleted_at IS NOT NULL AND NOT EXISTS "
                + "(SELECT 1 FROM plan_item p WHERE p.id = i.parent_id AND p.deleted_at = i.deleted_at) ORDER BY deleted_at DESC", PlanService::map);
    }

    public void restore(PlanItem item) throws SQLException {
        db.transaction(() -> {
            if (item.parentId() != null && find(item.parentId()).isEmpty()) {
                throw new IllegalArgumentException("The item that held this one is deleted too. Restore that one first.");
            }
            long stamp = db.query("SELECT deleted_at FROM plan_item WHERE id = ?", r -> r.getLong(1), item.id()).getFirst();
            return db.update(SUBTREE + "UPDATE plan_item SET deleted_at = NULL WHERE deleted_at = ? AND id IN (SELECT id FROM sub)", item.id(), stamp);
        });
    }

    public void setNotes(PlanItem item, Node document) throws SQLException {
        db.update("UPDATE plan_item SET notes_node = ? WHERE id = ?", document.id(), item.id());
    }

    public List<Entry> comments(PlanItem item) throws SQLException {
        return db.query("SELECT id, text, created_at FROM plan_comment WHERE item_id = ? ORDER BY id DESC", PlanService::entry, item.id());
    }

    public void addComment(PlanItem item, String text) throws SQLException {
        if (text.isBlank()) throw new IllegalArgumentException("Please write a comment first.");
        db.update("INSERT INTO plan_comment(item_id, text, created_at) VALUES (?,?,?)", item.id(), text.strip(), now());
    }

    public void deleteComment(Entry comment) throws SQLException {
        db.update("DELETE FROM plan_comment WHERE id = ?", comment.id());
    }

    public List<Entry> history(PlanItem item) throws SQLException {
        return db.query("SELECT id, what, created_at FROM plan_event WHERE item_id = ? ORDER BY id DESC", PlanService::entry, item.id());
    }

    /** Items whose name, description or comments contain every word. */
    public List<Hit> search(String text, int limit) throws SQLException {
        List<String> words = List.of(text.toLowerCase(Locale.ROOT).strip().split("\\s+"));
        if (words.getFirst().isEmpty()) return List.of();
        Map<Long, StringBuilder> comments = new HashMap<>();
        db.query("SELECT item_id, text FROM plan_comment ORDER BY id",
                r -> comments.computeIfAbsent(r.getLong(1), k -> new StringBuilder()).append('\n').append(r.getString(2)));
        List<Hit> hits = new ArrayList<>();
        for (PlanItem item : load().items.values().stream().sorted(ORDER).toList()) {
            String body = item.description() + comments.getOrDefault(item.id(), new StringBuilder());
            String all = (item.title() + "\n" + item.details().code() + "\n" + body).toLowerCase(Locale.ROOT);
            if (words.stream().allMatch(all::contains)) hits.add(new Hit(item, Workspace.excerpt(body, words)));
        }
        return hits.stream().limit(limit).toList();
    }

    // Contacts and lists

    public List<Contact> contacts(PlanItem project) throws SQLException {
        return db.query("SELECT id, project_id, name, type, phone, mail, note FROM project_contact WHERE project_id = ? ORDER BY name COLLATE NOCASE, id",
                r -> new Contact(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7)), project.id());
    }

    /** Adds a contact when its id is 0, otherwise stores the changes. */
    public Contact save(Contact c) throws SQLException {
        String name = Workspace.clean(c.name());
        String mail = c.mail().strip();
        if (!mail.isEmpty() && !mail.matches("[^\\s@]+@[^\\s@]+")) throw new IllegalArgumentException("That mail address is not complete: " + mail);
        long id = c.id();
        if (id == 0) {
            id = db.insert("INSERT INTO project_contact(project_id, name, type, phone, mail, note) VALUES (?,?,?,?,?,?)", c.projectId(), name, c.type(), c.phone().strip(), mail, c.note().strip());
        } else {
            db.update("UPDATE project_contact SET name = ?, type = ?, phone = ?, mail = ?, note = ? WHERE id = ?", name, c.type(), c.phone().strip(), mail, c.note().strip(), id);
        }
        return new Contact(id, c.projectId(), name, c.type(), c.phone().strip(), mail, c.note().strip());
    }

    /** Tasks that had this contact stay, without one. */
    public void delete(Contact contact) throws SQLException { db.update("DELETE FROM project_contact WHERE id = ?", contact.id()); }

    public List<String> options(Option kind) throws SQLException {
        return db.query("SELECT name FROM project_option WHERE kind = ? ORDER BY name", r -> r.getString(1), kind.name());
    }

    public void addOption(Option kind, String name) throws SQLException {
        String clean = Workspace.clean(name);
        if (options(kind).stream().anyMatch(clean::equalsIgnoreCase)) throw new IllegalArgumentException(clean + " is already in the list.");
        db.update("INSERT INTO project_option(kind, name) VALUES (?, ?)", kind.name(), clean);
    }

    /** Renames the type everywhere it is used. */
    public void renameOption(Option kind, String from, String to) throws SQLException {
        String clean = Workspace.clean(to);
        if (!clean.equalsIgnoreCase(from) && options(kind).stream().anyMatch(clean::equalsIgnoreCase)) throw new IllegalArgumentException(clean + " is already in the list.");
        db.transaction(() -> {
            db.update("UPDATE project_option SET name = ? WHERE kind = ? AND name = ?", clean, kind.name(), from);
            return db.update(kind == Option.PROJECT ? "UPDATE plan_item SET project_type = ? WHERE project_type = ?" : "UPDATE project_contact SET type = ? WHERE type = ?", clean, from);
        });
    }

    /** What already has this type keeps it. */
    public void removeOption(Option kind, String name) throws SQLException { db.update("DELETE FROM project_option WHERE kind = ? AND name = ?", kind.name(), name); }

    /** Every category, each followed by its sub-categories. */
    public List<Category> categories() throws SQLException {
        List<Category> rows = db.query("SELECT id, parent_id, name FROM plan_category ORDER BY name COLLATE NOCASE, id", r -> new Category(r.getLong("id"), id(r, "parent_id"), r.getString("name"), r.getString("name")));
        List<Category> result = new ArrayList<>();
        for (Category top : rows) {
            if (top.parentId() != null) continue;
            result.add(top);
            for (Category c : rows) {
                if (c.parentId() != null && c.parentId() == top.id()) {
                    result.add(new Category(c.id(), c.parentId(), c.name(), top.name() + " › " + c.name()));
                }
            }
        }
        return result;
    }

    /** Adds a category, or a sub-category when parent is given. */
    public void addCategory(Category parent, String name) throws SQLException {
        Long parentId = parent == null ? null : parent.parentId() == null ? Long.valueOf(parent.id()) : parent.parentId();
        String clean = Workspace.clean(name);
        requireNewCategory(parentId, clean, -1);
        db.update("INSERT INTO plan_category(parent_id, name) VALUES (?,?)", parentId, clean);
    }

    public void renameCategory(Category category, String name) throws SQLException {
        String clean = Workspace.clean(name);
        requireNewCategory(category.parentId(), clean, category.id());
        db.update("UPDATE plan_category SET name = ? WHERE id = ?", clean, category.id());
    }

    private void requireNewCategory(Long parent, String name, long except) throws SQLException {
        if (!db.query("SELECT 1 FROM plan_category WHERE parent_id IS ? AND name = ? COLLATE NOCASE AND id <> ?", r -> 1, parent, name, except).isEmpty()) {
            throw new IllegalArgumentException("There is already a category called " + name + ".");
        }
    }

    /** Removes a category. Its items move to the category above, or to none. */
    public void deleteCategory(Category category) throws SQLException {
        db.transaction(() -> {
            String family = "(SELECT id FROM plan_category WHERE id = ? OR parent_id = ?)";
            db.update("UPDATE plan_item SET category_id = ? WHERE category_id IN " + family, category.parentId(), category.id(), category.id());
            db.update("DELETE FROM plan_category WHERE parent_id = ?", category.id());
            return db.update("DELETE FROM plan_category WHERE id = ?", category.id());
        });
    }

    private String categoryPath(Long id) throws SQLException {
        if (id == null) return null;
        return categories().stream().filter(c -> c.id() == id).map(Category::path).findFirst().orElse(null);
    }

    private void logChange(long item, String field, Object before, Object after) throws SQLException {
        if (Objects.equals(before, after)) return;
        log(item, field + ": " + (before == null ? "none" : before) + " → " + (after == null ? "none" : after));
    }

    private void log(long item, String what) throws SQLException {
        db.update("INSERT INTO plan_event(item_id, what, created_at) VALUES (?,?,?)", item, what, now());
    }

    private static Entry entry(ResultSet r) throws SQLException {
        return new Entry(r.getLong(1), r.getString(2), Instant.ofEpochMilli(r.getLong(3)));
    }

    private static String text(LocalDate date) { return date == null ? null : date.toString(); }
    private static LocalDate date(String text) { return text == null ? null : LocalDate.parse(text); }
    private static long now() { return System.currentTimeMillis(); }

    private static Long id(ResultSet r, String column) throws SQLException {
        long value = r.getLong(column);
        return r.wasNull() ? null : value;
    }

    private static PlanItem map(ResultSet r) throws SQLException {
        return new PlanItem(r.getLong("id"), id(r, "parent_id"), Type.valueOf(r.getString("type")), Period.valueOf(r.getString("period")),
                r.getString("title"), r.getString("description"), id(r, "category_id"), date(r.getString("start_date")), date(r.getString("due_date")),
                Priority.valueOf(r.getString("priority")), Status.valueOf(r.getString("status")), r.getInt("percent"),
                r.getInt("from_children") != 0, Repeat.valueOf(r.getString("repeat")), id(r, "notes_node"),
                new PlanItem.Details(r.getString("code"), r.getString("project_type"), id(r, "goal_id"), id(r, "contact_id"), id(r, "estimated"), id(r, "actual")));
    }
}
