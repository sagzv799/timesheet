package io.github.sagzv799.timesheet.timesheet;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One person's week, shaped for the week screen: everything it needs in one response, including which
 * days the viewer may still change (so the screen never has to re-implement the rules).
 */
public record WeekView(
        LocalDate weekStart,
        LocalDate weekEnd,
        Person person,
        TimesheetStatus status,
        Instant submittedAt,
        Instant reopenedAt,
        LocalDate lockedThrough,
        List<Day> days,
        List<Row> rows,
        List<ProjectTotal> projects,
        int totalMinutes,
        BigDecimal totalHours,
        List<Entry> entries) {

    public record Person(long id, String name) {
    }

    /** {@code editable}: whether the viewer may add, change or delete time on this day. */
    public record Day(LocalDate date, int minutes, BigDecimal hours, boolean locked, boolean editable) {
    }

    /** A line of the weekly grid: one project and task, with minutes for each day Monday to Sunday. */
    public record Row(long projectId, String projectCode, long taskId, String taskName, List<Integer> days,
            int minutes, BigDecimal hours) {
    }

    public record ProjectTotal(long projectId, String code, String name, boolean billable, int minutes, BigDecimal hours) {
    }

    public record Entry(long id, LocalDate date, long projectId, String projectCode, long taskId, String taskName,
            int minutes, BigDecimal hours, String note, long version) {
    }
}
