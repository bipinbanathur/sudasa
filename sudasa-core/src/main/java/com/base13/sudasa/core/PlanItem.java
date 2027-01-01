package com.base13.sudasa.core;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/**
 * A goal, project, milestone, task or subtask. Dates are calendar days in the user's own time zone.
 * {@code percent} is what the user set; {@link PlanService#progress} gives the figure to show.
 */
public record PlanItem(long id, Long parentId, Type type, Period period, String title, String description,
                       Long categoryId, LocalDate start, LocalDate due, Priority priority, Status status,
                       int percent, boolean fromChildren, Repeat repeat, Long notesNode) {

    public enum Type {
        GOAL("Goal"), PROJECT("Project"), MILESTONE("Milestone"), TASK("Task"), SUBTASK("Subtask");
        private final String label;
        Type(String label) { this.label = label; }
        @Override public String toString() { return label; }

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
        YEAR("Year"), MONTH("Month"), WEEK("Week"), DAY("Day");
        private final String label;
        Period(String label) { this.label = label; }
        @Override public String toString() { return label; }

        public LocalDate first(LocalDate day) {
            return switch (this) {
                case YEAR -> day.withDayOfYear(1);
                case MONTH -> day.withDayOfMonth(1);
                case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                case DAY -> day;
            };
        }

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

    public PlanItem withType(Type v) { return new PlanItem(id, parentId, v, period, title, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withPeriod(Period v) { return new PlanItem(id, parentId, type, v, title, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withTitle(String v) { return new PlanItem(id, parentId, type, period, v, description, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withDescription(String v) { return new PlanItem(id, parentId, type, period, title, v, categoryId, start, due, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withCategory(Long v) { return new PlanItem(id, parentId, type, period, title, description, v, start, due, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withDates(LocalDate from, LocalDate to) { return new PlanItem(id, parentId, type, period, title, description, categoryId, from, to, priority, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withPriority(Priority v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, v, status, percent, fromChildren, repeat, notesNode); }
    public PlanItem withStatus(Status v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, v, percent, fromChildren, repeat, notesNode); }
    public PlanItem withPercent(int v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, v, fromChildren, repeat, notesNode); }
    public PlanItem withFromChildren(boolean v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, percent, v, repeat, notesNode); }
    public PlanItem withRepeat(Repeat v) { return new PlanItem(id, parentId, type, period, title, description, categoryId, start, due, priority, status, percent, fromChildren, v, notesNode); }

    /** Plans the item for one day, keeping its length. */
    public PlanItem rescheduled(LocalDate newDue) {
        LocalDate from = start == null || due == null ? start
                : newDue.minusDays(java.time.temporal.ChronoUnit.DAYS.between(start, due));
        return withDates(from != null && from.isAfter(newDue) ? newDue : from, newDue);
    }
}
