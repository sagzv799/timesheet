package io.github.sagzv799.timesheet.entry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.entry.TimeEntryService.EntryInput;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.rules.EditPolicy.Actor;
import io.github.sagzv799.timesheet.timesheet.TimesheetService;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Two requests for the same person at the same instant, on two threads, with real commits. Each
 * scenario runs many times: a race that only loses now and then is exactly the kind of bug this is for.
 *
 * <p>Not {@code @Transactional}: the point is what happens when separate transactions overlap, so each
 * call commits for real and the tables are emptied afterwards.
 */
@IntegrationTest
class ConcurrencyTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    static final int REPEATS = 20;

    @Autowired TimeEntryService entryService;
    @Autowired TimesheetService timesheetService;
    @Autowired TimeEntryRepository entries;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    Actor alice;
    Task dev;

    @BeforeEach
    void seed() {
        tx.executeWithoutResult(status -> {
            User user = users.save(new User("alice@firm.test", "Alice", "https://issuer.test", "alice"));
            alice = new Actor(user.getId(), false);
            Project acme = projects.save(new Project("ACME", "Website", "Acme", true));
            dev = tasks.save(new Task(acme.getId(), "Development"));
        });
    }

    @AfterEach
    void emptyTables() {
        jdbc.execute("truncate audit_log, time_entries, timesheets, timers, period_lock, tasks, projects, users restart identity cascade");
    }

    /** 16h already on the day; two 6h entries at once. Only one fits under 24h, so exactly one may land. */
    @RepeatedTest(REPEATS)
    void twoEntriesAtOnceCannotTogetherPushADayPast24Hours(org.junit.jupiter.api.RepetitionInfo run) throws Exception {
        LocalDate day = MONDAY.plusDays(run.getCurrentRepetition() % 7).plusWeeks(run.getCurrentRepetition());
        entryService.create(alice, input(day, "16"));

        List<Outcome> outcomes = race(
                () -> entryService.create(alice, input(day, "6")),
                () -> entryService.create(alice, input(day, "6")));

        assertThat(outcomes).filteredOn(Outcome::ok).hasSize(1);
        assertThat(outcomes).filteredOn(o -> "day_over_24h".equals(o.code())).hasSize(1);
        assertThat(entries.sumMinutesOnDay(alice.userId(), day, null)).isEqualTo(22 * 60);
    }

    /** Two saves based on the same version: one wins, the other is told it's stale. Nothing lost silently. */
    @RepeatedTest(REPEATS)
    void twoEditsOfTheSameVersionAtOnceOneWinsOneIsStale() throws Exception {
        long id = entryService.create(alice, input(MONDAY, "1")).getId();

        List<Outcome> outcomes = race(
                () -> entryService.update(alice, id, 0, new EntryInput(dev.getProjectId(), dev.getId(), MONDAY, "2", "first")),
                () -> entryService.update(alice, id, 0, new EntryInput(dev.getProjectId(), dev.getId(), MONDAY, "3", "second")));

        assertThat(outcomes).filteredOn(Outcome::ok).hasSize(1);
        assertThat(outcomes).filteredOn(o -> "stale".equals(o.code())).hasSize(1);
        TimeEntry saved = entries.findById(id).orElseThrow();
        assertThat(saved.getVersion()).isEqualTo(1);
        assertThat(saved.getNote()).isIn("first", "second");
    }

    /**
     * Submitting a week while an entry is being saved into it. Either order is fine (save then submit,
     * or submit then the save is refused), but time must never land in a week after it was submitted.
     */
    @RepeatedTest(REPEATS)
    void aSaveRacingASubmitNeverLandsInsideTheSubmittedWeek(org.junit.jupiter.api.RepetitionInfo run) throws Exception {
        LocalDate week = MONDAY.plusWeeks(run.getCurrentRepetition());

        List<Outcome> outcomes = race(
                () -> {
                    timesheetService.submit(alice, week);
                    return null;
                },
                () -> entryService.create(alice, input(week.plusDays(2), "1")));

        assertThat(outcomes.get(0).ok()).as("the submit always succeeds").isTrue();
        Outcome save = outcomes.get(1);
        assertThat(save.ok() || "week_submitted".equals(save.code())).as("save: %s", save).isTrue();

        // If the save landed, it must have been committed before the week was submitted.
        var submittedAt = jdbc.queryForObject(
                "select submitted_at from timesheets where user_id = ? and week_start = ?",
                java.sql.Timestamp.class, alice.userId(), week).toInstant();
        List<java.sql.Timestamp> created = jdbc.queryForList(
                "select created_at from time_entries where user_id = ? and work_date between ? and ?",
                java.sql.Timestamp.class, alice.userId(), week, week.plusDays(6));
        assertThat(created).hasSize(save.ok() ? 1 : 0);
        created.forEach(c -> assertThat(c.toInstant()).isBefore(submittedAt));
    }

    // ---- helpers ----

    /** What one side of a race ended with: success, or the API error code it got. */
    record Outcome(boolean ok, String code) {
    }

    private EntryInput input(LocalDate day, String duration) {
        return new EntryInput(dev.getProjectId(), dev.getId(), day, duration, null);
    }

    /** Runs both at the same instant (a barrier releases them together) and reports how each ended. */
    private List<Outcome> race(Callable<?> first, Callable<?> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<?> work : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        work.call();
                        return new Outcome(true, null);
                    } catch (ApiException e) {
                        return new Outcome(false, e.code());
                    } catch (ObjectOptimisticLockingFailureException e) {
                        return new Outcome(false, "stale"); // the API reports this as 409 stale too
                    }
                }));
            }
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
