package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@AutoConfigureMockMvc
class ApplicationSmokeTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void healthIsPublicAndUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void infoSaysWhichVersionIsRunning() throws Exception {
        mvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.app.version").value("dev"));
    }

    @Test
    void apiNeedsSignInAndAnswers401NotARedirect() throws Exception {
        mvc.perform(get("/api/anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void otherActuatorEndpointsAreNotPublic() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void sampleDataIsNotLoadedWithoutTheSeedProfile() {
        // Same configuration as AWS: only db/migration is on Flyway's path, so the seed never runs.
        Integer seedRuns = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where script like '%seed%'", Integer.class);
        assertThat(seedRuns).isZero();
    }

    @Test
    void flywayCreatedTheSessionTables() {
        Integer tables = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name in ('spring_session', 'spring_session_attributes')",
                Integer.class);
        assertThat(tables).isEqualTo(2);
    }
}
