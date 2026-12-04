package io.github.sagzv799.timesheet.timesheet;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One person's week (Monday to Sunday) and whether it has been submitted. A week with no row is open.
 */
@Entity
@Table(name = "timesheets")
public class Timesheet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "week_start", nullable = false, updatable = false)
    private LocalDate weekStart;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TimesheetStatus status = TimesheetStatus.OPEN;

    /** Most recent submission; kept after a reopen as history. */
    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reopened_at")
    private Instant reopenedAt;

    @Column(name = "reopened_by")
    private Long reopenedBy;

    protected Timesheet() {
        // for JPA
    }

    public Timesheet(Long userId, LocalDate weekStart) {
        if (weekStart.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("A week starts on a Monday, got " + weekStart);
        }
        this.userId = userId;
        this.weekStart = weekStart;
    }

    public void submit(Instant at) {
        if (status == TimesheetStatus.SUBMITTED) {
            throw new IllegalStateException("Week " + weekStart + " is already submitted");
        }
        status = TimesheetStatus.SUBMITTED;
        submittedAt = at;
    }

    public void reopen(Long adminId, Instant at) {
        if (status != TimesheetStatus.SUBMITTED) {
            throw new IllegalStateException("Week " + weekStart + " is not submitted");
        }
        status = TimesheetStatus.OPEN;
        reopenedBy = adminId;
        reopenedAt = at;
    }

    public boolean isSubmitted() {
        return status == TimesheetStatus.SUBMITTED;
    }

    /** What the audit log records about a week. */
    public record Snapshot(Long id, Long userId, LocalDate weekStart, TimesheetStatus status,
            Instant submittedAt, Instant reopenedAt, Long reopenedBy) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, userId, weekStart, status, submittedAt, reopenedAt, reopenedBy);
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public LocalDate getWeekStart() {
        return weekStart;
    }

    public TimesheetStatus getStatus() {
        return status;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getReopenedAt() {
        return reopenedAt;
    }

    public Long getReopenedBy() {
        return reopenedBy;
    }
}
