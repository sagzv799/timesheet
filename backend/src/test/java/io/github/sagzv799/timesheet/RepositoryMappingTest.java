package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditEntry;
import io.github.sagzv799.timesheet.audit.AuditEntryRepository;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.lock.PeriodLock;
import io.github.sagzv799.timesheet.lock.PeriodLockRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.timer.Timer;
import io.github.sagzv799.timesheet.timer.TimerRepository;
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.timesheet.TimesheetStatus;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

import jakarta.persistence.EntityManager;

/**
 * Entities really round-trip through Postgres. The app starting at all already proves each entity
 * matches the schema (Hibernate is set to {@code validate}); these check the queries and behaviour.
 * {@link #roundTrip()} flushes and clears, so reads come from the database, not Hibernate's cache.
 */
@SpringBootTest
@Transactional
@Import(TestcontainersConfiguration.class)
class RepositoryMappingTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimeEntryRepository entries;
    @Autowired TimesheetRepository timesheets;
    @Autowired TimerRepository timers;
    @Autowired PeriodLockRepository locks;
    @Autowired AuditEntryRepository audit;

    User alice;
    Project acme;
    Task dev;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.com", "Alice", "https://issuer.test", "alice-sub"));
        acme = projects.save(new Project("ACME", "Website rebuild", "Acme Corp", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
    }

    @Test
    void userIsFoundBySignInIdentityAndByEmailIgnoringCase() {
        roundTrip();
        assertThat(users.findByOidcIssuerAndOidcSubject("https://issuer.test", "alice-sub")).isPresent();
        assertThat(users.findByEmailIgnoreCase("ALICE@firm.com")).get()
                .satisfies(u -> {
                    assertThat(u.getName()).isEqualTo("Alice");
                    assertThat(u.isAdmin()).isFalse();
                    assertThat(u.getCreatedAt()).isNotNull();
                });
    }

    @Test
    void archivedProjectsAndTasksDropOutOfThePickers() {
        Project old = projects.save(new Project("OLD", "Finished work", "Old Client", true));
        Task oldTask = tasks.save(new Task(old.getId(), "Support"));
        Task meetings = tasks.save(new Task(acme.getId(), "Meetings"));
        old.archive(Instant.now());
        meetings.archive(Instant.now());
        roundTrip();

        assertThat(projects.findByArchivedAtIsNullOrderByCodeAsc()).extracting(Project::getCode).containsExactly("ACME");
        assertThat(tasks.findActiveByProjectIds(List.of(acme.getId(), old.getId())))
                .extracting(Task::getName).containsExactly("Development");
        // Still there for old entries that point at them.
        assertThat(tasks.findById(oldTask.getId())).isPresent();
    }

    @Test
    void entriesForAWeekAreInclusiveAtBothEnds() {
        entries.save(entry(MONDAY.minusDays(1), 60));     // Sunday before: outside
        entries.save(entry(MONDAY, 60));
        entries.save(entry(MONDAY.plusDays(6), 30));      // Sunday: inside
        entries.save(entry(MONDAY.plusDays(7), 60));      // next Monday: outside
        roundTrip();

        assertThat(entries.findByUserIdAndWorkDateBetweenOrderByWorkDateAscIdAsc(alice.getId(), MONDAY, MONDAY.plusDays(6)))
                .extracting(TimeEntry::getMinutes).containsExactly(60, 30);
    }

    @Test
    void dayTotalCanLeaveOutTheEntryBeingEdited() {
        TimeEntry first = entries.save(entry(MONDAY, 120));
        entries.save(entry(MONDAY, 45));
        entries.save(entry(MONDAY.plusDays(1), 480));
        roundTrip();

        assertThat(entries.sumMinutesOnDay(alice.getId(), MONDAY, null)).isEqualTo(165);
        assertThat(entries.sumMinutesOnDay(alice.getId(), MONDAY, first.getId())).isEqualTo(45);
        assertThat(entries.sumMinutesOnDay(alice.getId(), MONDAY.plusDays(2), null)).isZero();
    }

    @Test
    void editingBumpsTheVersionAndStripsTheNote() {
        TimeEntry saved = entries.save(entry(MONDAY, 60));
        roundTrip();

        TimeEntry loaded = entries.findById(saved.getId()).orElseThrow();
        loaded.change(acme.getId(), dev.getId(), MONDAY, 90, "  fixed login  ");
        roundTrip();

        TimeEntry reloaded = entries.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getVersion()).isEqualTo(1);
        assertThat(reloaded.getMinutes()).isEqualTo(90);
        assertThat(reloaded.getNote()).isEqualTo("fixed login");
    }

    @Test
    void staleEditIsRejectedInsteadOfOverwriting() {
        TimeEntry saved = entries.save(entry(MONDAY, 60));
        roundTrip();
        TimeEntry stale = entries.findById(saved.getId()).orElseThrow();
        em.detach(stale);

        // Someone else saves first.
        jdbc.update("update time_entries set minutes = 30, version = version + 1 where id = ?", saved.getId());

        stale.change(acme.getId(), dev.getId(), MONDAY, 90, "");
        assertThatThrownBy(() -> entries.save(stale)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void timesheetSubmitAndReopenAreStored() {
        Timesheet week = timesheets.save(new Timesheet(alice.getId(), MONDAY));
        week.submit(Instant.parse("2026-12-11T17:00:00Z"));
        roundTrip();

        Timesheet loaded = timesheets.findByUserIdAndWeekStart(alice.getId(), MONDAY).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(TimesheetStatus.SUBMITTED);

        loaded.reopen(alice.getId(), Instant.parse("2026-12-14T09:00:00Z"));
        roundTrip();
        assertThat(timesheets.findByUserIdAndWeekStart(alice.getId(), MONDAY)).get()
                .satisfies(t -> {
                    assertThat(t.getStatus()).isEqualTo(TimesheetStatus.OPEN);
                    assertThat(t.getReopenedBy()).isEqualTo(alice.getId());
                    assertThat(t.getSubmittedAt()).isNotNull(); // kept as history
                });
    }

    @Test
    void timerIsStoredUnderItsUser() {
        timers.save(new Timer(alice.getId(), acme.getId(), dev.getId(), "standup", Instant.now()));
        roundTrip();
        assertThat(timers.findById(alice.getId())).get().extracting(Timer::getNote).isEqualTo("standup");
    }

    @Test
    void periodLockIsAbsentUntilSetThenMoves() {
        assertThat(locks.current()).isEmpty();

        locks.save(new PeriodLock(LocalDate.of(2026, 11, 30), alice.getId(), Instant.now()));
        roundTrip();
        PeriodLock lock = locks.current().orElseThrow();
        assertThat(lock.covers(LocalDate.of(2026, 11, 30))).isTrue();
        assertThat(lock.covers(LocalDate.of(2026, 12, 1))).isFalse();

        lock.moveTo(LocalDate.of(2026, 12, 31), alice.getId(), Instant.now());
        roundTrip();
        assertThat(locks.current()).get().extracting(PeriodLock::getLockedThrough).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void auditEntryKeepsBeforeAndAfterAsJson() {
        audit.save(new AuditEntry(alice.getId(), "time_entry", 42L, AuditAction.UPDATE,
                "{\"minutes\": 60}", "{\"minutes\": 90}", Instant.now()));
        roundTrip();

        assertThat(audit.findByEntityAndEntityIdOrderByIdAsc("time_entry", 42L)).singleElement()
                .satisfies(a -> {
                    assertThat(a.getAction()).isEqualTo(AuditAction.UPDATE);
                    assertThat(a.getBeforeJson()).contains("\"minutes\"").contains("60");
                    assertThat(a.getAfterJson()).contains("90");
                });
    }

    private TimeEntry entry(LocalDate day, int minutes) {
        return new TimeEntry(alice.getId(), acme.getId(), dev.getId(), day, minutes, "");
    }

    private void roundTrip() {
        em.flush();
        em.clear();
    }
}
