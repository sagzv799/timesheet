package io.github.sagzv799.timesheet.entry;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Time one person spent on one task on one day. Duration only, in whole minutes (multiples of 15).
 * Whether it may still change is decided elsewhere, from its week's status and the period lock.
 */
@Entity
@Table(name = "time_entries")
public class TimeEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "task_id", nullable = false)
    private Long taskId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(nullable = false)
    private int minutes;

    @Column(nullable = false)
    private String note = "";

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TimeEntry() {
        // for JPA
    }

    public TimeEntry(Long userId, Long projectId, Long taskId, LocalDate workDate, int minutes, String note) {
        this.userId = userId;
        change(projectId, taskId, workDate, minutes, note);
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /** Replaces everything the user can edit. The owner never changes. */
    public void change(Long projectId, Long taskId, LocalDate workDate, int minutes, String note) {
        this.projectId = projectId;
        this.taskId = taskId;
        this.workDate = workDate;
        this.minutes = minutes;
        this.note = note == null ? "" : note.strip();
    }

    /** What the audit log records about an entry. */
    public record Snapshot(Long id, Long userId, Long projectId, Long taskId, LocalDate workDate,
            int minutes, String note, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, userId, projectId, taskId, workDate, minutes, note, version);
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getProjectId() {
        return projectId;
    }

    public Long getTaskId() {
        return taskId;
    }

    public LocalDate getWorkDate() {
        return workDate;
    }

    public int getMinutes() {
        return minutes;
    }

    public String getNote() {
        return note;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
