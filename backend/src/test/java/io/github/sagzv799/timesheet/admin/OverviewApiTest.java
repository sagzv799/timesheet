package io.github.sagzv799.timesheet.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * December 2025: Monday 1 Dec to Wednesday 31 Dec, so five weeks (1, 8, 15, 22, 29 Dec). Long past,
 * so every open week in it counts as overdue whatever day the tests run.
 */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class OverviewApiTest {

    static final LocalDate DEC_1 = LocalDate.of(2025, 12, 1);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimeEntryRepository entries;
    @Autowired TimesheetRepository timesheets;

    User alice;
    User bob;
    User dana;
    User leaver;
    User idleLeaver;
    Task acme;
    Task internal;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice Martin", "https://issuer.test", "alice"));
        bob = users.save(new User("bob@firm.test", "Bob Okafor", "https://issuer.test", "bob"));
        dana = new User("dana@firm.test", "Dana Reyes", "https://issuer.test", "dana");
        dana.changeRole(Role.ADMIN);
        users.save(dana);
        leaver = users.save(new User("lee@firm.test", "Lee Gone", "https://issuer.test", "lee"));
        leaver.deactivate();
        idleLeaver = users.save(new User("ida@firm.test", "Ida Idle", "https://issuer.test", "ida"));
        idleLeaver.deactivate();

        Project acmeProject = projects.save(new Project("ACME", "Website, phase 2", "Acme, Inc.", true));
        acme = tasks.save(new Task(acmeProject.getId(), "Development"));
        Project internalProject = projects.save(new Project("INTERNAL", "Internal", "Firm", false));
        internal = tasks.save(new Task(internalProject.getId(), "Training"));

        log(alice, acme, DEC_1, 480);                    // week of 1 Dec
        log(alice, internal, DEC_1.plusDays(1), 60);     // week of 1 Dec
        log(alice, acme, DEC_1.plusDays(7), 450);        // week of 8 Dec
        log(alice, acme, DEC_1.minusDays(1), 120);       // 30 Nov: outside the period
        log(bob, acme, DEC_1.plusDays(28), 300);         // Mon 29 Dec: inside
        log(bob, acme, DEC_1.plusDays(31), 240);         // Thu 1 Jan 2026: outside
        log(leaver, acme, DEC_1.plusDays(2), 90);        // deactivated, but logged time

        submit(alice, DEC_1);
        // Everyone joined before December, except Bob, who first signed in on Wednesday 17 December.
        for (User u : java.util.List.of(alice, dana, leaver, idleLeaver)) {
            ReflectionTestUtils.setField(u, "createdAt", Instant.parse("2025-11-01T09:00:00Z"));
        }
        ReflectionTestUtils.setField(bob, "createdAt", Instant.parse("2025-12-17T09:00:00Z"));
        users.flush();
    }

    @Nested
    class Overview {

        @Test
        void peopleByWeeksWithTotalsCountingOnlyDaysInThePeriod() throws Exception {
            mvc.perform(get("/api/admin/overview").param("from", "2025-12-01").param("to", "2025-12-31")
                            .with(TestSignIn.as(dana)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.weeks").value(contains("2025-12-01", "2025-12-08", "2025-12-15", "2025-12-22", "2025-12-29")))
                    // active people, plus the leaver who logged time; not the idle leaver; sorted by name
                    .andExpect(jsonPath("$.people[*].name").value(contains("Alice Martin", "Bob Okafor", "Dana Reyes", "Lee Gone")))
                    .andExpect(jsonPath("$.people[0].weeks[*].minutes").value(contains(540, 450, 0, 0, 0)))
                    .andExpect(jsonPath("$.people[0].weeks[0].status").value("SUBMITTED"))
                    .andExpect(jsonPath("$.people[0].weeks[0].overdue").value(false))
                    .andExpect(jsonPath("$.people[0].weeks[1].overdue").value(true))
                    .andExpect(jsonPath("$.people[0].totalMinutes").value(990))
                    .andExpect(jsonPath("$.people[0].overdueWeeks").value(4))
                    .andExpect(jsonPath("$.people[1].weeks[4].minutes").value(300)) // 1 Jan isn't in December
                    // Bob joined in the week of 15 Dec: the two weeks before aren't his to fill in
                    .andExpect(jsonPath("$.people[1].weeks[*].overdue").value(contains(false, false, true, true, true)))
                    .andExpect(jsonPath("$.people[1].overdueWeeks").value(3))
                    .andExpect(jsonPath("$.people[3].active").value(false))
                    .andExpect(jsonPath("$.people[3].overdueWeeks").value(0)) // a leaver owes nothing
                    .andExpect(jsonPath("$.weekTotals").value(contains(630, 450, 0, 0, 300)))
                    .andExpect(jsonPath("$.totalMinutes").value(1380))
                    .andExpect(jsonPath("$.totalHours").value(23.0));
        }

        @Test
        void periodsMustRunForwardsAndStayUnder27Weeks() throws Exception {
            mvc.perform(get("/api/admin/overview").param("from", "2025-12-31").param("to", "2025-12-01").with(TestSignIn.as(dana)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("bad_period"));
            mvc.perform(get("/api/admin/overview").param("from", "2025-01-01").param("to", "2025-12-31").with(TestSignIn.as(dana)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("period_too_long"));
            mvc.perform(get("/api/admin/overview").param("from", "2025-12-01").with(TestSignIn.as(dana)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void membersCannotSeeIt() throws Exception {
            mvc.perform(get("/api/admin/overview").param("from", "2025-12-01").param("to", "2025-12-31").with(TestSignIn.as(alice)))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    class Export {

        @Test
        void oneRowPerPersonProjectAndWeekWithHoursAndStatus() throws Exception {
            var response = mvc.perform(get("/api/admin/export.csv").param("from", "2025-12-01").param("to", "2025-12-31")
                            .with(TestSignIn.as(dana)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                    .andExpect(header().string("Content-Disposition",
                            "attachment; filename=\"timesheet-2025-12-01-to-2025-12-31.csv\""))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse();

            byte[] bytes = response.getContentAsByteArray();
            assertThat(bytes[0]).as("UTF-8 byte-order mark, for Excel").isEqualTo((byte) 0xEF);
            String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
            assertThat(csv.split("\r\n")).containsExactly(
                    "week_start,person,email,project_code,project_name,client,billable,hours,week_status",
                    "2025-12-01,Alice Martin,alice@firm.test,ACME,\"Website, phase 2\",\"Acme, Inc.\",yes,8.00,submitted",
                    "2025-12-01,Alice Martin,alice@firm.test,INTERNAL,Internal,Firm,no,1.00,submitted",
                    "2025-12-01,Lee Gone,lee@firm.test,ACME,\"Website, phase 2\",\"Acme, Inc.\",yes,1.50,open",
                    "2025-12-08,Alice Martin,alice@firm.test,ACME,\"Website, phase 2\",\"Acme, Inc.\",yes,7.50,open",
                    "2025-12-29,Bob Okafor,bob@firm.test,ACME,\"Website, phase 2\",\"Acme, Inc.\",yes,5.00,open");
        }

        @Test
        void aProjectNamedLikeAFormulaArrivesAsText() throws Exception {
            Project evil = projects.save(new Project("EVIL", "=HYPERLINK(\"http://x\",\"pay\")", "@client", true));
            Task task = tasks.save(new Task(evil.getId(), "Work"));
            log(bob, task, DEC_1.plusDays(15), 60);

            String csv = new String(mvc.perform(get("/api/admin/export.csv").param("from", "2025-12-15").param("to", "2025-12-21")
                    .with(TestSignIn.as(dana))).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);

            assertThat(csv).contains("EVIL,\"'=HYPERLINK(\"\"http://x\"\",\"\"pay\"\")\",'@client,yes,1.00,open");
        }

        @Test
        void membersCannotExport() throws Exception {
            mvc.perform(get("/api/admin/export.csv").param("from", "2025-12-01").param("to", "2025-12-31").with(TestSignIn.as(bob)))
                    .andExpect(status().isForbidden());
        }
    }

    private void log(User who, Task task, LocalDate day, int minutes) {
        entries.save(new TimeEntry(who.getId(), task.getProjectId(), task.getId(), day, minutes, ""));
    }

    private void submit(User who, LocalDate monday) {
        Timesheet week = new Timesheet(who.getId(), monday);
        week.submit(Instant.parse("2025-12-05T17:00:00Z"));
        timesheets.save(week);
    }
}
