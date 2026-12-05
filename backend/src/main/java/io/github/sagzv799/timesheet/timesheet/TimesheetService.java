package io.github.sagzv799.timesheet.timesheet;

import java.time.Clock;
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
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.rules.WeekMath;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Handing a week in, and an admin handing it back.
 *
 * <ul>
 *   <li><b>Submit</b> is the owner's own act: nobody submits for someone else. An empty week can be
 *       submitted (a holiday week is a real answer).</li>
 *   <li><b>Reopen</b> is admin-only and needs a reason, recorded in the audit log with who did it.
 *       Pointless reopens are refused: a week that isn't submitted, or one entirely inside the closed
 *       period (it would unlock nothing).</li>
 *   <li>Both take the same per-person lock as entry writes, so an edit can't land halfway through.</li>
 * </ul>
 */
@Service
public class TimesheetService {

    private final TimesheetRepository timesheets;
    private final PeriodLockRepository locks;
    private final UserRepository users;
    private final AuditLog audit;
    private final Clock clock;

    public TimesheetService(TimesheetRepository timesheets, PeriodLockRepository locks, UserRepository users,
            AuditLog audit, Clock clock) {
        this.timesheets = timesheets;
        this.locks = locks;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public void submit(Actor actor, LocalDate weekStart) {
        requireMonday(weekStart);
        long owner = actor.userId();
        users.lockById(owner).orElseThrow(() -> ApiException.notFound("User"));

        Timesheet week = timesheets.findByUserIdAndWeekStart(owner, weekStart)
                .orElseGet(() -> new Timesheet(owner, weekStart));
        if (week.isSubmitted()) {
            throw ApiException.conflict("already_submitted", "This week is already submitted.");
        }
        Timesheet.Snapshot before = week.getId() == null ? null : week.snapshot();
        week.submit(clock.instant());
        timesheets.saveAndFlush(week);
        audit.record(actor.userId(), AuditSubject.TIMESHEET, week.getId(), AuditAction.SUBMIT, before, week.snapshot());
    }

    @Transactional
    public void reopen(Actor admin, long ownerId, LocalDate weekStart, String reason) {
        requireMonday(weekStart);
        users.lockById(ownerId).orElseThrow(() -> ApiException.notFound("User"));

        Timesheet week = timesheets.findByUserIdAndWeekStart(ownerId, weekStart)
                .filter(Timesheet::isSubmitted)
                .orElseThrow(() -> ApiException.conflict("not_submitted", "This week isn't submitted, so there's nothing to reopen."));
        LocalDate weekEnd = weekStart.plusDays(6);
        boolean wholeWeekLocked = locks.current().map(PeriodLock::getLockedThrough)
                .map(lock -> !weekEnd.isAfter(lock))
                .orElse(false);
        if (wholeWeekLocked) {
            throw ApiException.conflict("period_locked",
                    "This whole week is in a closed period, so reopening it wouldn't let anything change.");
        }

        Timesheet.Snapshot before = week.snapshot();
        week.reopen(admin.userId(), clock.instant());
        timesheets.flush();
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("timesheet", week.snapshot());
        after.put("reason", reason.strip());
        audit.record(admin.userId(), AuditSubject.TIMESHEET, week.getId(), AuditAction.REOPEN, before, after);
    }

    private static void requireMonday(LocalDate weekStart) {
        if (!WeekMath.isWeekStart(weekStart)) {
            throw ApiException.badRequest("not_a_monday",
                    "Weeks start on a Monday. Did you mean " + WeekMath.weekStart(weekStart) + "?");
        }
    }
}
