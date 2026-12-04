package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What the app's own database role ({@code timesheet_app}, from V3) can and can't do, checked by
 * connecting as it. In AWS the app connects as this role; migrations run as the owner.
 *
 * <p>Every check runs in its own transaction that is rolled back, so nothing is left behind.
 */
@IntegrationTest
class AppDatabaseRoleTest {

    static final String PASSWORD = "test-only-password";

    @Autowired JdbcTemplate ownerJdbc;
    @Autowired DataSource dataSource;

    String url;

    @BeforeEach
    void letTheRoleLogIn() throws SQLException {
        ownerJdbc.execute("ALTER ROLE timesheet_app WITH LOGIN PASSWORD '" + PASSWORD + "'");
        try (Connection c = dataSource.getConnection()) {
            url = c.getMetaData().getURL();
        }
    }

    @Test
    void canDoEverythingTheAppDoesWithRows() throws SQLException {
        asApp(sql -> {
            long user = id(sql, "insert into users (email, name, oidc_issuer, oidc_subject) values ('a@firm.test', 'A', 'iss', 'sub-a') returning id");
            long project = id(sql, "insert into projects (code, name, client) values ('ROLE', 'Role test', 'Client') returning id");
            long task = id(sql, "insert into tasks (project_id, name) values (" + project + ", 'Dev') returning id");
            long entry = id(sql, "insert into time_entries (user_id, project_id, task_id, work_date, minutes) values ("
                    + user + ", " + project + ", " + task + ", date '2026-12-07', 60) returning id");
            sql.executeUpdate("update time_entries set minutes = 90 where id = " + entry);
            sql.executeUpdate("delete from time_entries where id = " + entry);
            sql.executeUpdate("insert into timesheets (user_id, week_start) values (" + user + ", date '2026-12-07')");
            sql.executeUpdate("insert into audit_log (actor_id, entity, entity_id, action, after_json) values ("
                    + user + ", 'time_entry', " + entry + ", 'CREATE', '{}')");
            sql.executeQuery("select * from audit_log").close();
            // Spring Session's tables: sign-in writes these.
            sql.executeUpdate("delete from spring_session where expiry_time < 0");
        });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "update audit_log set action = 'DELETE'",
            "delete from audit_log",
            "truncate audit_log",
    })
    void cannotRewriteTheAuditTrail(String statement) {
        assertThatThrownBy(() -> asApp(sql -> sql.execute(statement)))
                .isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).as("permission denied").isEqualTo("42501"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "create table sneaky (id int)",
            "drop table time_entries",
            "alter table time_entries drop constraint time_entries_minutes_valid",
            "drop trigger audit_log_no_update_or_delete on audit_log",
            "truncate time_entries",
    })
    void cannotChangeTheSchemaOrWipeTables(String statement) {
        assertThatThrownBy(() -> asApp(sql -> sql.execute(statement)))
                .isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).as("permission denied or not owner").isIn("42501", "42P01"));
    }

    @Test
    void cannotReadOrEditMigrationHistory() {
        assertThatThrownBy(() -> asApp(sql -> sql.executeQuery("select * from flyway_schema_history").close()))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("42501"));
    }

    @Test
    void cannotGiveItselfMorePower() {
        assertThatThrownBy(() -> asApp(sql -> sql.execute("alter role timesheet_app superuser")))
                .isInstanceOf(SQLException.class);
    }

    // ---- helpers ----

    interface Work {
        void run(Statement sql) throws SQLException;
    }

    private void asApp(Work work) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, "timesheet_app", PASSWORD)) {
            c.setAutoCommit(false);
            try (Statement sql = c.createStatement()) {
                work.run(sql);
            } finally {
                c.rollback();
            }
        }
    }

    private static long id(Statement sql, String insertReturningId) throws SQLException {
        try (var rs = sql.executeQuery(insertReturningId)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
