package io.github.sagzv799.timesheet.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.sagzv799.timesheet.TestcontainersConfiguration;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Not {@code @Transactional}: these tests are about what happens when transactions commit and roll
 * back, so each one drives its own transactions with {@link TransactionTemplate} and the tables are
 * emptied afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditLogTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired AuditLog auditLog;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimeEntryRepository entries;

    long alice;
    long acme;
    long dev;

    @BeforeEach
    void seed() {
        tx.executeWithoutResult(status -> {
            alice = users.save(new User("alice@firm.com", "Alice", "https://issuer.test", "alice-sub")).getId();
            acme = projects.save(new Project("ACME", "Website rebuild", "Acme Corp", true)).getId();
            dev = tasks.save(new Task(acme, "Development")).getId();
        });
    }

    @AfterEach
    void emptyTables() {
        // TRUNCATE isn't a row-level DELETE, so the append-only trigger doesn't fire. Fine for tests;
        // in AWS the app's database user won't own the tables, so it can't truncate them (Phase 3).
        jdbc.execute("truncate audit_log, time_entries, timesheets, timers, period_lock, tasks, projects, users restart identity cascade");
    }

    @Test
    void changeAndItsAuditRowCommitTogether() {
        long entryId = tx.execute(status -> {
            TimeEntry entry = entries.save(new TimeEntry(alice, acme, dev, MONDAY, 90, "kickoff"));
            auditLog.created(alice, AuditSubject.TIME_ENTRY, entry.getId(), entry.snapshot());
            return entry.getId();
        });

        assertThat(entries.existsById(entryId)).isTrue();
        assertThat(auditLog.historyOf(AuditSubject.TIME_ENTRY, entryId)).singleElement()
                .satisfies(a -> {
                    assertThat(a.getAction()).isEqualTo(AuditAction.CREATE);
                    assertThat(a.getActorId()).isEqualTo(alice);
                    assertThat(a.getAt()).isNotNull();
                });
    }

    @Test
    void whenTheChangeRollsBackTheAuditRowGoesWithIt() {
        AtomicLong entryId = new AtomicLong();

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            TimeEntry entry = entries.save(new TimeEntry(alice, acme, dev, MONDAY, 90, ""));
            entryId.set(entry.getId());
            auditLog.created(alice, AuditSubject.TIME_ENTRY, entry.getId(), entry.snapshot());
            throw new IllegalStateException("something later in the request failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(entries.existsById(entryId.get())).isFalse();
        assertThat(auditLog.historyOf(AuditSubject.TIME_ENTRY, entryId.get())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from audit_log", Integer.class)).isZero();
    }

    @Test
    void recordingOutsideATransactionIsRefused() {
        // Without this, a caller could audit a change that is then never saved, or save one that is never audited.
        assertThatThrownBy(() -> auditLog.created(alice, AuditSubject.TIME_ENTRY, 1L, "{}"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void createUpdateDeleteKeepTheRightSnapshots() {
        long entryId = tx.execute(status -> {
            TimeEntry entry = entries.save(new TimeEntry(alice, acme, dev, MONDAY, 60, "draft"));
            auditLog.created(alice, AuditSubject.TIME_ENTRY, entry.getId(), entry.snapshot());
            return entry.getId();
        });
        tx.executeWithoutResult(status -> {
            TimeEntry entry = entries.findById(entryId).orElseThrow();
            TimeEntry.Snapshot before = entry.snapshot();
            entry.change(acme, dev, MONDAY.plusDays(1), 90, "final");
            entries.flush();
            auditLog.updated(alice, AuditSubject.TIME_ENTRY, entryId, before, entry.snapshot());
        });
        tx.executeWithoutResult(status -> {
            TimeEntry entry = entries.findById(entryId).orElseThrow();
            auditLog.deleted(alice, AuditSubject.TIME_ENTRY, entryId, entry.snapshot());
            entries.delete(entry);
        });

        var history = auditLog.historyOf(AuditSubject.TIME_ENTRY, entryId);
        assertThat(history).extracting(AuditEntry::getAction)
                .containsExactly(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.DELETE);

        AuditEntry create = history.get(0);
        assertThat(create.getBeforeJson()).isNull();
        assertThat(field(create.getAfterJson(), "minutes").asInt()).isEqualTo(60);

        AuditEntry update = history.get(1);
        assertThat(field(update.getBeforeJson(), "workDate").asString()).isEqualTo("2026-12-07");
        assertThat(field(update.getAfterJson(), "workDate").asString()).isEqualTo("2026-12-08");
        assertThat(field(update.getBeforeJson(), "note").asString()).isEqualTo("draft");
        assertThat(field(update.getAfterJson(), "note").asString()).isEqualTo("final");
        assertThat(field(update.getAfterJson(), "version").asLong()).isEqualTo(1);

        AuditEntry delete = history.get(2);
        assertThat(delete.getAfterJson()).isNull();
        assertThat(field(delete.getBeforeJson(), "minutes").asInt()).isEqualTo(90);

        // The entry is gone, but its last state survives in the log.
        assertThat(entries.existsById(entryId)).isFalse();
    }

    @Test
    void theSystemCanBeTheActor() {
        tx.executeWithoutResult(status ->
                auditLog.created(null, AuditSubject.USER, alice, new UserSnapshot(alice, "alice@firm.com")));

        assertThat(auditLog.historyOf(AuditSubject.USER, alice)).singleElement()
                .extracting(AuditEntry::getActorId).isNull();
    }

    @Test
    void anAuditRowNeedsABeforeOrAnAfter() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                auditLog.record(alice, AuditSubject.TIME_ENTRY, 1L, AuditAction.UPDATE, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    record UserSnapshot(long id, String email) {
    }

    private JsonNode field(String jsonText, String name) {
        JsonNode node = json.readTree(jsonText).get(name);
        assertThat(node).as("field %s in %s", name, jsonText).isNotNull();
        return node;
    }
}
