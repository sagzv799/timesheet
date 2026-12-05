package io.github.sagzv799.timesheet.admin;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.rules.Durations;
import io.github.sagzv799.timesheet.rules.WeekMath;
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.timesheet.TimesheetStatus;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Everyone's time for a period: the admin overview (people × weeks) and the CSV export.
 *
 * <p>Only time on days inside the period counts: asking for December includes the week of 30 November,
 * but only its December days. People shown: everyone active, plus anyone deactivated who logged time
 * in the period (their hours still have to be billed). A week is overdue once it's over and still
 * not submitted, but not for weeks before someone first signed in. Three queries, however big the period.
 */
@Service
public class OverviewService {

    /** One person's week. {@code overdue}: the week is over and still not submitted. */
    public record WeekCell(LocalDate weekStart, TimesheetStatus status, Instant submittedAt, int minutes,
            BigDecimal hours, boolean overdue) {
    }

    public record PersonRow(long userId, String name, String email, boolean active, List<WeekCell> weeks,
            int totalMinutes, BigDecimal totalHours, int overdueWeeks) {
    }

    public record Overview(LocalDate from, LocalDate to, List<LocalDate> weeks, List<PersonRow> people,
            List<Integer> weekTotals, int totalMinutes, BigDecimal totalHours) {
    }

    private final UserRepository users;
    private final TimeEntryRepository entries;
    private final TimesheetRepository timesheets;
    private final ProjectRepository projects;
    private final Clock clock;

    public OverviewService(UserRepository users, TimeEntryRepository entries, TimesheetRepository timesheets,
            ProjectRepository projects, Clock clock) {
        this.users = users;
        this.entries = entries;
        this.timesheets = timesheets;
        this.projects = projects;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Overview overview(Period period) {
        LocalDate today = LocalDate.now(clock);
        List<LocalDate> weeks = WeekMath.weekStartsCovering(period.from(), period.to());
        List<TimeEntry> inPeriod = entries.findByWorkDateBetweenOrderByUserIdAscWorkDateAscIdAsc(period.from(), period.to());
        Map<String, Timesheet> sheets = timesheets.findByWeekStartBetween(weeks.getFirst(), weeks.getLast()).stream()
                .collect(Collectors.toMap(t -> key(t.getUserId(), t.getWeekStart()), Function.identity()));

        Map<String, Integer> minutes = new HashMap<>();
        for (TimeEntry e : inPeriod) {
            minutes.merge(key(e.getUserId(), WeekMath.weekStart(e.getWorkDate())), e.getMinutes(), Integer::sum);
        }
        Set<Long> loggedTime = inPeriod.stream().map(TimeEntry::getUserId).collect(Collectors.toSet());

        List<PersonRow> people = new ArrayList<>();
        int[] weekTotals = new int[weeks.size()];
        for (User user : people(loggedTime)) {
            LocalDate joined = LocalDate.ofInstant(user.getCreatedAt(), clock.getZone());
            List<WeekCell> cells = new ArrayList<>(weeks.size());
            int total = 0;
            int overdue = 0;
            for (int i = 0; i < weeks.size(); i++) {
                LocalDate monday = weeks.get(i);
                Optional<Timesheet> sheet = Optional.ofNullable(sheets.get(key(user.getId(), monday)));
                TimesheetStatus status = sheet.map(Timesheet::getStatus).orElse(TimesheetStatus.OPEN);
                int m = minutes.getOrDefault(key(user.getId(), monday), 0);
                // Overdue: over and not submitted, for someone who was here then and still is. A leaver's
                // open weeks aren't anyone's to-do, and nobody owes weeks from before their first sign-in
                // (unless they logged time in them anyway).
                boolean wasHere = m > 0 || !WeekMath.weekEnd(monday).isBefore(joined);
                boolean isOverdue = user.isActive() && wasHere && status == TimesheetStatus.OPEN
                        && WeekMath.weekEnd(monday).isBefore(today);
                cells.add(new WeekCell(monday, status, sheet.map(Timesheet::getSubmittedAt).orElse(null), m,
                        Durations.toHours(m), isOverdue));
                total += m;
                weekTotals[i] += m;
                overdue += isOverdue ? 1 : 0;
            }
            people.add(new PersonRow(user.getId(), user.getName(), user.getEmail(), user.isActive(), cells, total,
                    Durations.toHours(total), overdue));
        }
        int grand = java.util.Arrays.stream(weekTotals).sum();
        return new Overview(period.from(), period.to(), weeks, people,
                java.util.Arrays.stream(weekTotals).boxed().toList(), grand, Durations.toHours(grand));
    }

    /**
     * The CSV export: one row per person, project and week, hours with two decimals. A tidy shape that
     * pivots in any spreadsheet. Starts with a byte-order mark so Excel reads names as UTF-8.
     */
    @Transactional(readOnly = true)
    public byte[] exportCsv(Period period) {
        List<TimeEntry> inPeriod = entries.findByWorkDateBetweenOrderByUserIdAscWorkDateAscIdAsc(period.from(), period.to());
        Map<Long, User> usersById = users.findAll().stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, Project> projectsById = projects.findAllById(inPeriod.stream().map(TimeEntry::getProjectId).distinct().toList())
                .stream().collect(Collectors.toMap(Project::getId, Function.identity()));
        List<LocalDate> weeks = WeekMath.weekStartsCovering(period.from(), period.to());
        Map<String, Timesheet> sheets = timesheets.findByWeekStartBetween(weeks.getFirst(), weeks.getLast()).stream()
                .collect(Collectors.toMap(t -> key(t.getUserId(), t.getWeekStart()), Function.identity()));

        record Line(LocalDate week, User user, Project project) {
        }
        Map<Line, Integer> totals = new TreeMap<>(Comparator.comparing(Line::week)
                .thenComparing(l -> l.user().getName())
                .thenComparing(l -> l.user().getId())
                .thenComparing(l -> l.project().getCode()));
        for (TimeEntry e : inPeriod) {
            totals.merge(new Line(WeekMath.weekStart(e.getWorkDate()), usersById.get(e.getUserId()),
                    projectsById.get(e.getProjectId())), e.getMinutes(), Integer::sum);
        }

        CsvWriter csv = new CsvWriter().row(List.of("week_start", "person", "email", "project_code", "project_name",
                "client", "billable", "hours", "week_status"));
        totals.forEach((line, mins) -> {
            Timesheet sheet = sheets.get(key(line.user().getId(), line.week()));
            csv.row(java.util.Arrays.asList(line.week().toString(), line.user().getName(), line.user().getEmail(),
                    line.project().getCode(), line.project().getName(), line.project().getClient(),
                    line.project().isBillable() ? "yes" : "no", Durations.toHours(mins),
                    sheet != null && sheet.isSubmitted() ? "submitted" : "open"));
        });
        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[body.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, withBom, 3, body.length);
        return withBom;
    }

    private List<User> people(Set<Long> loggedTime) {
        return users.findAll().stream()
                .filter(u -> u.isActive() || loggedTime.contains(u.getId()))
                .sorted(Comparator.comparing(User::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(User::getId))
                .toList();
    }

    private static String key(long userId, LocalDate weekStart) {
        return userId + "@" + weekStart;
    }
}
