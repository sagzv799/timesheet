package io.github.sagzv799.timesheet.lock;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * "Books closed through" date set by finance. Entries on or before it can't change. There is only ever
 * one row (id 1); no row means nothing is locked.
 */
@Entity
@Table(name = "period_lock")
public class PeriodLock {

    public static final short SINGLETON_ID = 1;

    @Id
    private Short id = SINGLETON_ID;

    @Column(name = "locked_through", nullable = false)
    private LocalDate lockedThrough;

    @Column(name = "locked_by", nullable = false)
    private Long lockedBy;

    @Column(name = "locked_at", nullable = false)
    private Instant lockedAt;

    protected PeriodLock() {
        // for JPA
    }

    public PeriodLock(LocalDate lockedThrough, Long lockedBy, Instant lockedAt) {
        moveTo(lockedThrough, lockedBy, lockedAt);
    }

    public void moveTo(LocalDate lockedThrough, Long lockedBy, Instant lockedAt) {
        this.lockedThrough = lockedThrough;
        this.lockedBy = lockedBy;
        this.lockedAt = lockedAt;
    }

    /** True if the date is on or before the lock date. */
    public boolean covers(LocalDate date) {
        return !date.isAfter(lockedThrough);
    }

    /** What the audit log records about the lock. */
    public record Snapshot(LocalDate lockedThrough, Long lockedBy, Instant lockedAt) {
    }

    public Snapshot snapshot() {
        return new Snapshot(lockedThrough, lockedBy, lockedAt);
    }

    public Short getId() {
        return id;
    }

    public LocalDate getLockedThrough() {
        return lockedThrough;
    }

    public Long getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }
}
