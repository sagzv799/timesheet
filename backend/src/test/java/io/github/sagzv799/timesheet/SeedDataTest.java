package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;

/**
 * The sample data loads under the {@code seed} profile, survives being run twice, and respects every
 * rule in the schema (it's loaded through the same constraints as real data, so if it loads, it's valid).
 * Runs with its own Spring context and therefore its own database.
 */
@SpringBootTest
@ActiveProfiles({"local", "seed"})
@Import(TestcontainersConfiguration.class)
class SeedDataTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    @Test
    void seedLoadsPeopleProjectsAndTwoWeeksOfEntries() {
        assertThat(counts()).containsAllEntriesOf(Map.of(
                "users", 3, "projects", 4, "tasks", 8, "time_entries", 16, "timesheets", 1));

        assertThat(jdbc.queryForObject("select role from users where email = 'dana@firm.test'", String.class))
                .isEqualTo("ADMIN");
        // Alice's last week is a full 40 hours, and it's the submitted one.
        assertThat(jdbc.queryForObject("""
                select sum(e.minutes) from time_entries e
                join users u on u.id = e.user_id
                join timesheets t on t.user_id = u.id and e.work_date between t.week_start and t.week_start + 6
                where u.email = 'alice@firm.test' and t.status = 'SUBMITTED'
                """, Integer.class)).isEqualTo(40 * 60);
    }

    @Test
    void runningTheSeedAgainChangesNothing() {
        Map<String, Integer> before = counts();

        new ResourceDatabasePopulator(new ClassPathResource("db/seed/R__dev_seed.sql")).execute(dataSource);

        assertThat(counts()).isEqualTo(before);
    }

    private Map<String, Integer> counts() {
        return Map.of(
                "users", count("users"),
                "projects", count("projects"),
                "tasks", count("tasks"),
                "time_entries", count("time_entries"),
                "timesheets", count("timesheets"));
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
