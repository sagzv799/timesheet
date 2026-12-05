package io.github.sagzv799.timesheet.timer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryService;
import io.github.sagzv799.timesheet.entry.TimeEntryService.EntryInput;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.rules.Durations;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * A running timer: at most one per person, kept in the database so it survives reloads, other tabs and
 * deploys. Stopping it logs a normal time entry through {@link TimeEntryService}, so every rule for
 * logging time applies (closed books, submitted week, 24 hours in a day, archived project).
 *
 * <ul>
 *   <li><b>Rounded up to 15 minutes</b>, like typed durations, so a 3-minute call is 0:15, never 0.</li>
 *   <li><b>Booked on the day it started</b>, in the person's own time zone: the browser says which day
 *       that was. A timer left running overnight still lands on the day the work began.</li>
 *   <li><b>A forgotten timer can be corrected</b>: stopping can give the duration to log instead, so a
 *       timer left on over the weekend doesn't have to be logged as 60 hours first.</li>
 *   <li>If logging is refused, the timer keeps running: nothing is lost, and it can be corrected or
 *       discarded.</li>
 * </ul>
 */
@Service
public class TimerService {

    public record TimerView(long projectId, String projectCode, String projectName, long taskId, String taskName,
            String note, Instant startedAt, Instant now) {
    }

    private final TimerRepository timers;
    private final TimeEntryService entries;
    private final ProjectRepository projects;
    private final TaskRepository tasks;
    private final UserRepository users;
    private final Clock clock;

    public TimerService(TimerRepository timers, TimeEntryService entries, ProjectRepository projects,
            TaskRepository tasks, UserRepository users, Clock clock) {
        this.timers = timers;
        this.entries = entries;
        this.projects = projects;
        this.tasks = tasks;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<TimerView> current(long userId) {
        return timers.findById(userId).map(this::view);
    }

    @Transactional
    public TimerView start(long userId, long projectId, long taskId, String note) {
        lockPerson(userId);
        if (timers.existsById(userId)) {
            throw ApiException.conflict("timer_running", "A timer is already running. Stop it first.");
        }
        entries.checkProjectAndTask(projectId, taskId, true);
        Timer timer = timers.saveAndFlush(new Timer(userId, projectId, taskId, note, clock.instant()));
        return view(timer);
    }

    /**
     * Logs the timer as an entry and removes it, in one transaction.
     *
     * @param day      the day it started where the person is; defaults to the server's idea of it
     * @param duration what to log instead of the elapsed time ("1.5", "1:30", "90m"), or null
     */
    @Transactional
    public TimeEntry stop(Actor actor, LocalDate day, String duration) {
        lockPerson(actor.userId());
        Timer timer = timers.findById(actor.userId())
                .orElseThrow(() -> ApiException.conflict("no_timer", "No timer is running."));
        LocalDate started = LocalDate.ofInstant(timer.getStartedAt(), clock.getZone());
        if (day != null && Math.abs(day.toEpochDay() - started.toEpochDay()) > 1) {
            // Time zones put the start at most a day either side of the server's date.
            throw ApiException.badRequest("bad_day", "That isn't the day the timer started.");
        }
        boolean override = duration != null && !duration.isBlank();
        if (!override && Duration.between(timer.getStartedAt(), clock.instant()).toMinutes() > Durations.MAX_MINUTES) {
            throw ApiException.conflict("timer_too_long",
                    "This timer has been running for over 24 hours. Say how much time to log instead.");
        }
        String toLog = override ? duration : elapsed(timer);
        TimeEntry entry = entries.create(actor, new EntryInput(timer.getProjectId(), timer.getTaskId(),
                day != null ? day : started, toLog, timer.getNote()));
        timers.delete(timer);
        return entry;
    }

    @Transactional
    public void discard(long userId) {
        lockPerson(userId);
        Timer timer = timers.findById(userId)
                .orElseThrow(() -> ApiException.conflict("no_timer", "No timer is running."));
        timers.delete(timer);
    }

    /** Whole minutes elapsed, at least one, as a duration Durations reads ("90m"); it rounds up to 15. */
    private String elapsed(Timer timer) {
        long seconds = Duration.between(timer.getStartedAt(), clock.instant()).toSeconds();
        long minutes = Math.max(1, (seconds + 59) / 60);
        return minutes + "m";
    }

    private TimerView view(Timer timer) {
        Project project = projects.findById(timer.getProjectId()).orElseThrow();
        Task task = tasks.findById(timer.getTaskId()).orElseThrow();
        return new TimerView(project.getId(), project.getCode(), project.getName(), task.getId(), task.getName(),
                timer.getNote(), timer.getStartedAt(), clock.instant());
    }

    private void lockPerson(long userId) {
        users.lockById(userId).orElseThrow(() -> ApiException.notFound("User"));
    }
}
