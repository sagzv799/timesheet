package io.github.sagzv799.timesheet.timer;

import java.time.Instant;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * A running timer. Keyed by the user, so a person can have at most one. Stopping it turns it into a
 * normal time entry (TimerService).
 */
@Entity
@Table(name = "timers")
public class Timer implements Persistable<Long> {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "task_id", nullable = false)
    private Long taskId;

    @Column(nullable = false)
    private String note = "";

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    /**
     * The id is the user's, assigned by us rather than generated, so Spring Data can't tell a new timer
     * from an existing one. Without this it would SELECT before every INSERT.
     */
    @Transient
    private boolean isNew = true;

    protected Timer() {
        // for JPA
    }

    public Timer(Long userId, Long projectId, Long taskId, String note, Instant startedAt) {
        this.userId = userId;
        this.projectId = projectId;
        this.taskId = taskId;
        this.note = note == null ? "" : note.strip();
        this.startedAt = startedAt;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }

    @Override
    public Long getId() {
        return userId;
    }

    @Override
    public boolean isNew() {
        return isNew;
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

    public String getNote() {
        return note;
    }

    public Instant getStartedAt() {
        return startedAt;
    }
}
