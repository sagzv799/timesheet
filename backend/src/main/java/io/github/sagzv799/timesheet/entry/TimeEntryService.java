package io.github.sagzv799.timesheet.entry;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.lock.PeriodLock;
import io.github.sagzv799.timesheet.lock.PeriodLockRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.rules.Durations;
import io.github.sagzv799.timesheet.rules.EditPolicy;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.rules.EditPolicy.Decision;
import io.github.sagzv799.timesheet.rules.EditPolicy.Denied;
import io.github.sagzv799.timesheet.rules.EditPolicy.Slot;
import io.github.sagzv799.timesheet.rules.WeekMath;
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Creating, changing and deleting time entries. Each write, in one transaction:
 * <ol>
 *   <li>locks the owner's user row, so one person's changes happen one at a time;</li>
 *   <li>checks the version the caller last saw (edits and deletes): a stale copy gets 409 {@code stale};</li>
 *   <li>reads the duration ({@link Durations}: rounds up to 15 minutes, at most 24 hours);</li>
 *   <li>checks the project and task: real, the task belongs to the project, and neither archived when
 *       time is newly put on them;</li>
 *   <li>asks {@link EditPolicy} whether this person may touch these dates (owner, lock, submitted week);</li>
 *   <li>keeps the owner's day at or under 24 hours;</li>
 *   <li>saves and writes the audit row.</li>
 * </ol>
 */
@Service
public class TimeEntryService {

    /** What the caller wants the entry to be. {@code duration} is text as typed ("1.5", "1:30", "90m"). */
    public record EntryInput(long projectId, long taskId, LocalDate date, String duration, String note) {
    }

    private final TimeEntryRepository entries;
    private final ProjectRepository projects;
    private final TaskRepository tasks;
    private final TimesheetRepository timesheets;
    private final PeriodLockRepository locks;
    private final UserRepository users;
    private final AuditLog audit;

    public TimeEntryService(TimeEntryRepository entries, ProjectRepository projects, TaskRepository tasks,
            TimesheetRepository timesheets, PeriodLockRepository locks, UserRepository users, AuditLog audit) {
        this.entries = entries;
        this.projects = projects;
        this.tasks = tasks;
        this.timesheets = timesheets;
        this.locks = locks;
        this.users = users;
        this.audit = audit;
    }

    /** Logs time for the actor themselves. */
    @Transactional
    public TimeEntry create(Actor actor, EntryInput input) {
        long owner = actor.userId();
        lockPerson(owner);
        int minutes = Durations.parse(input.duration());
        checkProjectAndTask(input.projectId(), input.taskId(), true);
        allowOrThrow(EditPolicy.check(actor, slot(owner, input.date()), lockedThrough()));
        checkDayTotal(owner, input.date(), minutes, null);

        TimeEntry entry = entries.saveAndFlush(
                new TimeEntry(owner, input.projectId(), input.taskId(), input.date(), minutes, input.note()));
        audit.created(actor.userId(), AuditSubject.TIME_ENTRY, entry.getId(), entry.snapshot());
        return entry;
    }

    @Transactional
    public TimeEntry update(Actor actor, long entryId, long expectedVersion, EntryInput input) {
        TimeEntry entry = visibleEntry(actor, entryId);
        lockPerson(entry.getUserId());
        checkVersion(entry, expectedVersion);
        int minutes = Durations.parse(input.duration());

        // Newly putting time on a project or task needs it active; leaving an entry where it is doesn't,
        // so archiving a project doesn't freeze last week's typos.
        boolean movingProjectOrTask = input.projectId() != entry.getProjectId() || input.taskId() != entry.getTaskId();
        checkProjectAndTask(input.projectId(), input.taskId(), movingProjectOrTask);

        Optional<LocalDate> lock = lockedThrough();
        allowOrThrow(EditPolicy.checkMove(actor, slot(entry.getUserId(), entry.getWorkDate()),
                slot(entry.getUserId(), input.date()), lock));
        checkDayTotal(entry.getUserId(), input.date(), minutes, entry.getId());

        TimeEntry.Snapshot before = entry.snapshot();
        entry.change(input.projectId(), input.taskId(), input.date(), minutes, input.note());
        entries.flush(); // bumps the version now, so the response and the audit row carry the new one
        if (!entry.snapshot().equals(before)) {
            audit.updated(actor.userId(), AuditSubject.TIME_ENTRY, entry.getId(), before, entry.snapshot());
        }
        return entry;
    }

    @Transactional
    public void delete(Actor actor, long entryId, long expectedVersion) {
        TimeEntry entry = visibleEntry(actor, entryId);
        lockPerson(entry.getUserId());
        checkVersion(entry, expectedVersion);
        allowOrThrow(EditPolicy.check(actor, slot(entry.getUserId(), entry.getWorkDate()), lockedThrough()));

        // The row goes; its last state lives on in the audit log.
        audit.deleted(actor.userId(), AuditSubject.TIME_ENTRY, entry.getId(), entry.snapshot());
        entries.delete(entry);
    }

    // ---- checks --------------------------------------------------------------------------------------

    /** Someone else's entry is "not found" to a member: they can't see it, so we don't confirm it exists. */
    private TimeEntry visibleEntry(Actor actor, long entryId) {
        return entries.findById(entryId)
                .filter(e -> actor.admin() || e.getUserId() == actor.userId())
                .orElseThrow(() -> ApiException.notFound("Time entry"));
    }

    private void lockPerson(long userId) {
        users.lockById(userId).orElseThrow(() -> ApiException.notFound("User"));
    }

    private static void checkVersion(TimeEntry entry, long expectedVersion) {
        if (entry.getVersion() != expectedVersion) {
            throw ApiException.conflict("stale", "Someone else changed this since you loaded it. Reload and try again.");
        }
    }

    /** The project exists, the task belongs to it, and (if {@code mustBeActive}) neither is archived. */
    public void checkProjectAndTask(long projectId, long taskId, boolean mustBeActive) {
        Project project = projects.findById(projectId)
                .orElseThrow(() -> ApiException.badRequest("invalid_task", "That project doesn't exist."));
        Task task = tasks.findById(taskId)
                .filter(t -> t.getProjectId() == projectId)
                .orElseThrow(() -> ApiException.badRequest("invalid_task", "That task doesn't belong to that project."));
        if (mustBeActive && (project.isArchived() || task.isArchived())) {
            throw ApiException.conflict("archived",
                    (project.isArchived() ? "Project " + project.getCode() : "Task " + task.getName())
                            + " is archived, so no new time can be logged against it.");
        }
    }

    private void checkDayTotal(long userId, LocalDate day, int minutes, Long excludeEntryId) {
        int already = entries.sumMinutesOnDay(userId, day, excludeEntryId);
        if (already + minutes > Durations.MAX_MINUTES) {
            throw new ApiException(HttpStatus.CONFLICT, "day_over_24h",
                    "That would put " + day + " over 24 hours (" + Durations.format(already) + " already logged).",
                    java.util.Map.of("alreadyMinutes", already));
        }
    }

    private Slot slot(long ownerId, LocalDate date) {
        boolean submitted = timesheets.findByUserIdAndWeekStart(ownerId, WeekMath.weekStart(date))
                .map(Timesheet::isSubmitted)
                .orElse(false);
        return new Slot(ownerId, date, submitted);
    }

    private Optional<LocalDate> lockedThrough() {
        return locks.current().map(PeriodLock::getLockedThrough);
    }

    /** EditPolicy's answer, as the API reports it. */
    static void allowOrThrow(Decision decision) {
        if (decision instanceof Denied denied) {
            throw switch (denied.reason()) {
                case NOT_OWNER -> ApiException.notFound("Time entry");
                case PERIOD_LOCKED -> ApiException.conflict("period_locked", denied.reason().message());
                case WEEK_SUBMITTED -> ApiException.conflict("week_submitted", denied.reason().message());
            };
        }
    }
}
