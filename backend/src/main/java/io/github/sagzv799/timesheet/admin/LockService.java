package io.github.sagzv799.timesheet.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.lock.PeriodLock;
import io.github.sagzv799.timesheet.lock.PeriodLockRepository;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * "Books closed through" a date: nothing on or before it can change, for anyone (EditPolicy).
 *
 * <ul>
 *   <li>Only up to today: finance closes periods that are over.</li>
 *   <li>Moving it earlier (reopening closed books) or clearing it is allowed, because mistakes happen,
 *       but every change is audited with who, when and the reason given.</li>
 * </ul>
 */
@Service
public class LockService {

    public record LockView(LocalDate lockedThrough, String lockedBy, Instant lockedAt) {
    }

    private final PeriodLockRepository locks;
    private final UserRepository users;
    private final AuditLog audit;
    private final Clock clock;

    public LockService(PeriodLockRepository locks, UserRepository users, AuditLog audit, Clock clock) {
        this.locks = locks;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public LockView current() {
        return locks.current()
                .map(l -> new LockView(l.getLockedThrough(),
                        users.findById(l.getLockedBy()).map(User::getName).orElse(null), l.getLockedAt()))
                .orElse(new LockView(null, null, null));
    }

    @Transactional
    public LockView set(long adminId, LocalDate lockedThrough, String reason) {
        if (lockedThrough.isAfter(LocalDate.now(clock))) {
            throw ApiException.badRequest("lock_in_future", "Books can only be closed up to today.");
        }
        PeriodLock lock = locks.current().orElse(null);
        if (lock != null && lock.getLockedThrough().equals(lockedThrough)) {
            return current(); // nothing changes, nothing to audit
        }
        PeriodLock.Snapshot before = lock == null ? null : lock.snapshot();
        if (lock == null) {
            lock = new PeriodLock(lockedThrough, adminId, clock.instant());
        } else {
            lock.moveTo(lockedThrough, adminId, clock.instant());
        }
        locks.saveAndFlush(lock);
        audit.record(adminId, AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID, AuditAction.LOCK,
                before, withReason(lock.snapshot(), reason));
        return current();
    }

    @Transactional
    public void clear(long adminId, String reason) {
        PeriodLock lock = locks.current()
                .orElseThrow(() -> ApiException.conflict("not_locked", "No period is closed, so there's nothing to clear."));
        audit.record(adminId, AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID, AuditAction.DELETE,
                lock.snapshot(), withReason(null, reason));
        locks.delete(lock);
    }

    private static Map<String, Object> withReason(PeriodLock.Snapshot lock, String reason) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("lock", lock);
        after.put("reason", reason == null || reason.isBlank() ? null : reason.strip());
        return after;
    }
}
