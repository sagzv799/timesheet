package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database is the last line of defence: these rules hold even if a bug in the Java code tries to
 * break them. Each test runs in a transaction that is rolled back, so tests don't see each other's rows.
 */
@SpringBootTest
@Transactional
@Import(TestcontainersConfiguration.class)
class SchemaConstraintsTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired
    JdbcTemplate jdbc;

    long alice;
    long acme;
    long acmeDev;
    long otherProjectTask;

    @BeforeEach
    void seed() {
        alice = insertUser("alice@firm.com", "alice-sub");
        acme = insertProject("ACME");
        acmeDev = insertTask(acme, "Development");
        otherProjectTask = insertTask(insertProject("NWIND"), "Support");
    }

    @Nested
    class TimeEntries {

        @Test
        void validEntryIsAccepted() {
            insertEntry(acme, acmeDev, 90);
            assertThat(jdbc.queryForObject("select count(*) from time_entries", Integer.class)).isEqualTo(1);
        }

        @ParameterizedTest(name = "{0} minutes is rejected")
        @ValueSource(ints = {0, -15, 20, 1455})
        void minutesMustBePositiveQuarterHoursAndAtMostADay(int minutes) {
            assertThatThrownBy(() -> insertEntry(acme, acmeDev, minutes))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("time_entries_minutes_valid");
        }

        @Test
        void taskMustBelongToTheEntrysProject() {
            assertThatThrownBy(() -> insertEntry(acme, otherProjectTask, 60))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("time_entries_task_in_project");
        }

        @Test
        void noteIsCappedAt500Characters() {
            assertThatThrownBy(() -> jdbc.update(
                    "insert into time_entries (user_id, project_id, task_id, work_date, minutes, note) values (?, ?, ?, ?, 60, ?)",
                    alice, acme, acmeDev, MONDAY, "x".repeat(501)))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("time_entries_note_length");
        }
    }

    @Nested
    class Timesheets {

        @Test
        void weekMustStartOnMonday() {
            assertThatThrownBy(() -> insertTimesheet(MONDAY.plusDays(1), "OPEN"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("timesheets_week_starts_monday");
        }

        @Test
        void onlyOneTimesheetPerUserPerWeek() {
            insertTimesheet(MONDAY, "OPEN");
            assertThatThrownBy(() -> insertTimesheet(MONDAY, "OPEN"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("timesheets_user_week_unique");
        }

        @Test
        void submittedWeekMustRecordWhenItWasSubmitted() {
            assertThatThrownBy(() -> insertTimesheet(MONDAY, "SUBMITTED"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("timesheets_submitted_has_time");
        }

        @Test
        void unknownStatusIsRejected() {
            assertThatThrownBy(() -> insertTimesheet(MONDAY, "APPROVED"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("timesheets_status_valid");
        }
    }

    @Nested
    class Others {

        @Test
        void emailIsUniqueIgnoringCase() {
            assertThatThrownBy(() -> insertUser("Alice@Firm.com", "another-sub"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("users_email_unique");
        }

        @Test
        void projectCodeMustBeShortUppercase() {
            assertThatThrownBy(() -> insertProject("acme corp"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("projects_code_format");
        }

        @Test
        void atMostOneRunningTimerPerUser() {
            insertTimer();
            assertThatThrownBy(this::insertTimer)
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("timers_pkey");
        }

        @Test
        void periodLockIsASingleRow() {
            jdbc.update("insert into period_lock (locked_through, locked_by) values (?, ?)", MONDAY, alice);
            assertThatThrownBy(() -> jdbc.update(
                    "insert into period_lock (id, locked_through, locked_by) values (2, ?, ?)", MONDAY, alice))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("period_lock_single_row");
        }

        @Test
        void auditLogRowsCannotBeChanged() {
            long id = insertAudit();
            assertThatThrownBy(() -> jdbc.update("update audit_log set action = 'DELETE' where id = ?", id))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .rootCause().hasMessageContaining("append-only");
        }

        @Test
        void auditLogRowsCannotBeDeleted() {
            long id = insertAudit();
            assertThatThrownBy(() -> jdbc.update("delete from audit_log where id = ?", id))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .rootCause().hasMessageContaining("append-only");
        }

        private void insertTimer() {
            jdbc.update("insert into timers (user_id, project_id, task_id, started_at) values (?, ?, ?, now())",
                    alice, acme, acmeDev);
        }

        private long insertAudit() {
            return jdbc.queryForObject(
                    "insert into audit_log (actor_id, entity, entity_id, action) values (?, 'time_entry', 1, 'CREATE') returning id",
                    Long.class, alice);
        }
    }

    // ---- helpers ----

    private long insertUser(String email, String subject) {
        return jdbc.queryForObject(
                "insert into users (email, name, oidc_issuer, oidc_subject) values (?, ?, 'https://issuer.test', ?) returning id",
                Long.class, email, email, subject);
    }

    private long insertProject(String code) {
        return jdbc.queryForObject(
                "insert into projects (code, name, client) values (?, ?, 'Client') returning id", Long.class, code, code);
    }

    private long insertTask(long projectId, String name) {
        return jdbc.queryForObject(
                "insert into tasks (project_id, name) values (?, ?) returning id", Long.class, projectId, name);
    }

    private void insertEntry(long projectId, long taskId, int minutes) {
        jdbc.update("insert into time_entries (user_id, project_id, task_id, work_date, minutes) values (?, ?, ?, ?, ?)",
                alice, projectId, taskId, MONDAY, minutes);
    }

    private void insertTimesheet(LocalDate weekStart, String status) {
        jdbc.update("insert into timesheets (user_id, week_start, status) values (?, ?, ?)", alice, weekStart, status);
    }
}
