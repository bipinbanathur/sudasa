package com.base13.sudasa.core;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/**
 * A goal, project, milestone, task or subtask. Dates are calendar days in the user's own time zone.
 * {@code percent} is what the user set; {@link PlanService#progress} gives the figure to show.
 */
public record PlanItem(long id, Long parentId, Type type, Period period, String title, String description,
                       Long categoryId, LocalDate start, LocalDate due, Priority priority, Status status,
                       int percent, boolean fromChildren, Repeat repeat, Long notesNode, Details details) {

    /**
     * What projects need. {@code code} and {@code projectType} belong to a project. {@code goalId} links a task to a goal of its
     * project and {@code contactId} to a person there. Money is in hundredths, and null when it was not given.
     */
    public record Details(String code, String projectType, Long goalId, Long contactId, Long estimated, Long actual) {
        public static final Details NONE = new Details("", "", null, null, null, null);
        public Details withCode(String v) { return new Details(v.strip(), projectType, goalId, contactId, estimated, actual); }
        public Details withProjectType(String v) { return new Details(code, v, goalId, contactId, estimated, actual); }
        public Details withGoal(Long v) { return new Details(code, projectType, v, contactId, estimated, actual); }
        public Details withContact(Long v) { return new Details(code, projectType, goalId, v, estimated, actual); }
        public Details withEstimated(Long v) { return new Details(code, projectType, goalId, contactId, v, actual); }
        public Details withActual(Long v) { return new Details(code, projectType, goalId, contactId, estimated, v); }
    }

    public enum Type {
        GOAL("Goal"), PROJECT("Project"), MILESTONE("Milestone"), TASK("Task"), SUBTASK("Sub task");
        private final String label;
        Type(String label) { this.label = label; }
        @Override public String toString() { return label; }

        /** Whether a sub task can be inside. */
        public boolean holdsSubtasks() { return this == TASK || this == SUBTASK; }

        /** What is usually added inside this type. */
        public Type child() {
            return switch (this) { case GOAL -> PROJECT; case PROJECT, MILESTONE -> TASK; case TASK, SUBTASK -> SUBTASK; };
        }
    }

    public enum Priority {
        HIGH("High"), MEDIUM("Medium"), LOW("Low");
        private final String label;
        Priority(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum Status {
        NOT_STARTED("Not started"), IN_PROGRESS("In progress"), ON_HOLD("On hold"), BLOCKED("Blocked"),
        COMPLETED("Completed"), CANCELLED("Cancelled");
        private final String label;
        Status(String label) { this.label = label; }
        @Override public String toString() { return label; }
        public boolean open() { return this != COMPLETED && this != CANCELLED; }
    }

    public enum Repeat {
        NONE("Does not repeat"), DAILY("Every day"), WEEKLY("Every week"), MONTHLY("Every month"), YEARLY("Every year");
        private final String label;
        Repeat(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    /** Which plan an item belongs to, from broad to detailed. */
    public enum Period {
        YEAR("Year", "Yearly"), MONTH("Month", "Monthly"), WEEK("Week", "Weekly"), DAY("Day", "Daily");
        private final String label;
        private final String plan;
        Period(String label, String plan) { this.label = label; this.plan = plan; }
        /** Such as "Monthly". */
        public String plan() { return plan; }
        @Override public String toString() { return label; }

        public LocalDate first(LocalDate day) {
            return switch (this) {
                case YEAR -> day.withDayOfYear(1);
                case MONTH -> day.withDayOfMonth(1);
                case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                case DAY -> day;
            };
        }

        /** The order in which plans are listed. */
        public static List<Period> listed() { return List.of(DAY, WEEK, MONTH, YEAR); }

        public LocalDate last(LocalDate day) { return move(first(day), 1).minusDays(1); }

        public LocalDate move(LocalDate day, int by) {
            return switch (this) {
                case YEAR -> day.plusYears(by);
                case MONTH -> day.plusMonths(by);
                case WEEK -> day.plusWeeks(by);
                case DAY -> day.plusDays(by);
            };
        }

        public Type usualType() {
            return switch (this) { case YEAR -> Type.GOAL; case MONTH -> Type.PROJECT; case WEEK, DAY -> Type.TASK; };
        }
    }

    public boolean overdue(LocalDate today) { return status.open() && due != null && due.isBefore(today); }

    public PlanItem withType(Type v) { return new PlanItem(id, parentId, v, period, title, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withPeriod(Period v) { return new PlanItem(id, parentId, type, v, title, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withTitle(String v) { return new PlanItem(id, parentId, type, period, v, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withDescription(String v) { return new PlanItem(id, parentId, type, period, title, v, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withCategory(Long v) { return new PlanItem(id, parentId, type, period, title, description, v, start, due, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withDates(LocalDate from, LocalDate to) { return new PlanItem(id, parentId, type, period, title, description, categoryId, from, to, priority, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withPriority(Priority v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, v, status, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withStatus(Status v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, v, percent, fromChildren, repeat, notesNode, details); }
    public PlanItem withPercent(int v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, v, fromChildren, repeat, notesNode, details); }
    public PlanItem withFromChildren(boolean v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, percent, v, repeat, notesNode, details); }
    public PlanItem withRepeat(Repeat v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, percent, fromChildren, v, notesNode, details); }

    public PlanItem withDetails(Details v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode, v); }

    /** Puts the item in the plan for the day, week, month or year that holds {@code day}. It ends when that period ends. */
    public PlanItem plannedFor(Period in, LocalDate day) { return withPeriod(in).withDates(in.first(day), in.last(day)); }

    /** A new start takes the end of its day, week, month or year along. The end can still be changed afterwards. */
    public PlanItem startingOn(LocalDate day) { return withDates(day, day == null ? due : period.last(day)); }
}
