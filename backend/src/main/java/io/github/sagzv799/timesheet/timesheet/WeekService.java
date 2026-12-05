package io.github.sagzv799.timesheet.timesheet;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.lock.PeriodLock;
import io.github.sagzv799.timesheet.lock.PeriodLockRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.rules.Durations;
import io.github.sagzv799.timesheet.rules.EditPolicy;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.rules.EditPolicy.Slot;
import io.github.sagzv799.timesheet.rules.WeekMath;
import io.github.sagzv799.timesheet.timesheet.WeekView.Day;
import io.github.sagzv799.timesheet.timesheet.WeekView.Entry;
import io.github.sagzv799.timesheet.timesheet.WeekView.Person;
import io.github.sagzv799.timesheet.timesheet.WeekView.ProjectTotal;
import io.github.sagzv799.timesheet.timesheet.WeekView.Row;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/** Builds a person's week. Six small queries, however many entries there are. */
@Service
public class WeekService {

    private final UserRepository users;
    private final TimeEntryRepository entries;
    private final ProjectRepository projects;
    private final TaskRepository tasks;
    private final TimesheetRepository timesheets;
    private final PeriodLockRepository locks;

    public WeekService(UserRepository users, TimeEntryRepository entries, ProjectRepository projects,
            TaskRepository tasks, TimesheetRepository timesheets, PeriodLockRepository locks) {
        this.users = users;
        this.entries = entries;
        this.projects = projects;
        this.tasks = tasks;
        this.timesheets = timesheets;
        this.locks = locks;
    }

    /**
     * @param ownerId whose week; a member may only ask for their own (anyone else's is "not found")
     */
    @Transactional(readOnly = true)
    public WeekView week(Actor viewer, long ownerId, LocalDate weekStart) {
        if (!WeekMath.isWeekStart(weekStart)) {
            throw ApiException.badRequest("not_a_monday",
                    "Weeks start on a Monday. Did you mean " + WeekMath.weekStart(weekStart) + "?");
        }
        if (!viewer.admin() && viewer.userId() != ownerId) {
            throw ApiException.notFound("Week");
        }
        User owner = users.findById(ownerId).orElseThrow(() -> ApiException.notFound("Week"));
        LocalDate weekEnd = weekStart.plusDays(6);

        List<TimeEntry> weekEntries = entries.findByUserIdAndWorkDateBetweenOrderByWorkDateAscIdAsc(ownerId, weekStart, weekEnd);
        Map<Long, Project> projectsById = byId(projects.findAllById(ids(weekEntries, TimeEntry::getProjectId)), Project::getId);
        Map<Long, Task> tasksById = byId(tasks.findAllById(ids(weekEntries, TimeEntry::getTaskId)), Task::getId);
        Optional<Timesheet> timesheet = timesheets.findByUserIdAndWeekStart(ownerId, weekStart);
        Optional<LocalDate> lockedThrough = locks.current().map(PeriodLock::getLockedThrough);
        boolean submitted = timesheet.map(Timesheet::isSubmitted).orElse(false);

        List<Day> days = new ArrayList<>(7);
        for (LocalDate date : WeekMath.daysOfWeek(weekStart)) {
            int minutes = weekEntries.stream().filter(e -> e.getWorkDate().equals(date)).mapToInt(TimeEntry::getMinutes).sum();
            boolean locked = lockedThrough.map(lock -> !date.isAfter(lock)).orElse(false);
            boolean editable = EditPolicy.check(viewer, new Slot(ownerId, date, submitted), lockedThrough).allowed();
            days.add(new Day(date, minutes, Durations.toHours(minutes), locked, editable));
        }

        int total = weekEntries.stream().mapToInt(TimeEntry::getMinutes).sum();
        return new WeekView(
                weekStart, weekEnd,
                new Person(owner.getId(), owner.getName()),
                timesheet.map(Timesheet::getStatus).orElse(TimesheetStatus.OPEN),
                timesheet.map(Timesheet::getSubmittedAt).orElse(null),
                timesheet.map(Timesheet::getReopenedAt).orElse(null),
                lockedThrough.orElse(null),
                days,
                rows(weekStart, weekEntries, projectsById, tasksById),
                projectTotals(weekEntries, projectsById),
                total, Durations.toHours(total),
                weekEntries.stream().map(e -> entry(e, projectsById, tasksById)).toList());
    }

    /** One row per project + task, minutes per weekday; sorted by project code, then task name. */
    private static List<Row> rows(LocalDate weekStart, List<TimeEntry> weekEntries, Map<Long, Project> projects,
            Map<Long, Task> tasks) {
        record Key(long projectId, long taskId) {
        }
        Map<Key, int[]> grid = new LinkedHashMap<>();
        for (TimeEntry e : weekEntries) {
            int[] perDay = grid.computeIfAbsent(new Key(e.getProjectId(), e.getTaskId()), k -> new int[7]);
            perDay[(int) (e.getWorkDate().toEpochDay() - weekStart.toEpochDay())] += e.getMinutes();
        }
        return grid.entrySet().stream()
                .map(cell -> {
                    Project p = projects.get(cell.getKey().projectId());
                    Task t = tasks.get(cell.getKey().taskId());
                    int sum = java.util.Arrays.stream(cell.getValue()).sum();
                    return new Row(p.getId(), p.getCode(), t.getId(), t.getName(),
                            java.util.Arrays.stream(cell.getValue()).boxed().toList(), sum, Durations.toHours(sum));
                })
                .sorted(Comparator.comparing(Row::projectCode).thenComparing(Row::taskName))
                .toList();
    }

    private static List<ProjectTotal> projectTotals(List<TimeEntry> weekEntries, Map<Long, Project> projects) {
        Map<Long, Integer> minutesByProject = weekEntries.stream()
                .collect(Collectors.groupingBy(TimeEntry::getProjectId, Collectors.summingInt(TimeEntry::getMinutes)));
        return minutesByProject.entrySet().stream()
                .map(total -> {
                    Project p = projects.get(total.getKey());
                    return new ProjectTotal(p.getId(), p.getCode(), p.getName(), p.isBillable(), total.getValue(),
                            Durations.toHours(total.getValue()));
                })
                .sorted(Comparator.comparing(ProjectTotal::code))
                .toList();
    }

    private static Entry entry(TimeEntry e, Map<Long, Project> projects, Map<Long, Task> tasks) {
        return new Entry(e.getId(), e.getWorkDate(), e.getProjectId(), projects.get(e.getProjectId()).getCode(),
                e.getTaskId(), tasks.get(e.getTaskId()).getName(), e.getMinutes(), Durations.toHours(e.getMinutes()),
                e.getNote(), e.getVersion());
    }

    private static List<Long> ids(List<TimeEntry> list, Function<TimeEntry, Long> id) {
        return list.stream().map(id).distinct().toList();
    }

    private static <T> Map<Long, T> byId(List<T> list, Function<T, Long> id) {
        return list.stream().collect(Collectors.toMap(id, Function.identity()));
    }
}
