package io.github.sagzv799.timesheet.timesheet;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.lock.PeriodLock;
import io.github.sagzv799.timesheet.lock.PeriodLockRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class WeekApiTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimeEntryRepository entries;
    @Autowired TimesheetRepository timesheets;
    @Autowired PeriodLockRepository locks;

    User alice;
    User bob;
    User dana;
    Task acmeDev;
    Task acmeDesign;
    Task internalTraining;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice Martin", "https://issuer.test", "alice"));
        bob = users.save(new User("bob@firm.test", "Bob", "https://issuer.test", "bob"));
        dana = new User("dana@firm.test", "Dana", "https://issuer.test", "dana");
        dana.changeRole(Role.ADMIN);
        users.save(dana);

        Project acme = projects.save(new Project("ACME", "Website", "Acme", true));
        acmeDev = tasks.save(new Task(acme.getId(), "Development"));
        acmeDesign = tasks.save(new Task(acme.getId(), "Design"));
        Project internal = projects.save(new Project("INTERNAL", "Internal", "Firm", false));
        internalTraining = tasks.save(new Task(internal.getId(), "Training"));
    }

    @Test
    void anEmptyWeekHasSevenZeroDaysAndIsOpen() throws Exception {
        mvc.perform(get("/api/weeks/" + MONDAY).with(TestSignIn.as(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekStart").value("2026-12-07"))
                .andExpect(jsonPath("$.weekEnd").value("2026-12-13"))
                .andExpect(jsonPath("$.person.name").value("Alice Martin"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-07"))
                .andExpect(jsonPath("$.days[6].date").value("2026-12-13"))
                .andExpect(jsonPath("$.days[*].minutes").value(contains(0, 0, 0, 0, 0, 0, 0)))
                .andExpect(jsonPath("$.days[*].editable").value(contains(true, true, true, true, true, true, true)))
                .andExpect(jsonPath("$.totalMinutes").value(0))
                .andExpect(jsonPath("$.rows.length()").value(0))
                .andExpect(jsonPath("$.lockedThrough").doesNotExist());
    }

    @Test
    void totalsPerDayPerProjectAndAGridRowPerTask() throws Exception {
        log(alice, acmeDev, MONDAY, 240, "a");
        log(alice, acmeDev, MONDAY, 60, "b");             // same cell twice: summed
        log(alice, acmeDesign, MONDAY.plusDays(1), 120, null);
        log(alice, internalTraining, MONDAY.plusDays(4), 90, null);
        log(alice, acmeDev, MONDAY.plusDays(6), 15, null); // Sunday counts
        log(alice, acmeDev, MONDAY.minusDays(1), 480, null); // Sunday before: not this week
        log(alice, acmeDev, MONDAY.plusDays(7), 480, null);  // next Monday: not this week
        log(bob, acmeDev, MONDAY, 480, null);               // someone else's time

        mvc.perform(get("/api/weeks/" + MONDAY).with(TestSignIn.as(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[*].minutes").value(contains(300, 120, 0, 0, 90, 0, 15)))
                .andExpect(jsonPath("$.days[0].hours").value(5.0))
                .andExpect(jsonPath("$.totalMinutes").value(525))
                .andExpect(jsonPath("$.totalHours").value(8.75))
                // grid: sorted by project code, then task name
                .andExpect(jsonPath("$.rows.length()").value(3))
                .andExpect(jsonPath("$.rows[0].projectCode").value("ACME"))
                .andExpect(jsonPath("$.rows[0].taskName").value("Design"))
                .andExpect(jsonPath("$.rows[0].days").value(contains(0, 120, 0, 0, 0, 0, 0)))
                .andExpect(jsonPath("$.rows[1].taskName").value("Development"))
                .andExpect(jsonPath("$.rows[1].days").value(contains(300, 0, 0, 0, 0, 0, 15)))
                .andExpect(jsonPath("$.rows[1].minutes").value(315))
                .andExpect(jsonPath("$.rows[2].projectCode").value("INTERNAL"))
                // per project, with billable for the totals the admin export will need
                .andExpect(jsonPath("$.projects[*].code").value(contains("ACME", "INTERNAL")))
                .andExpect(jsonPath("$.projects[0].minutes").value(435))
                .andExpect(jsonPath("$.projects[1].billable").value(false))
                // the entries themselves, in date order, with names attached
                .andExpect(jsonPath("$.entries.length()").value(5))
                .andExpect(jsonPath("$.entries[0].projectCode").value("ACME"))
                .andExpect(jsonPath("$.entries[0].taskName").value("Development"))
                .andExpect(jsonPath("$.entries[0].note").value("a"))
                .andExpect(jsonPath("$.entries[0].version").value(0));
    }

    @Test
    void aSubmittedWeekSaysSoAndNoDayIsEditable() throws Exception {
        Timesheet week = new Timesheet(alice.getId(), MONDAY);
        week.submit(Instant.parse("2026-12-11T17:00:00Z"));
        timesheets.save(week);

        mvc.perform(get("/api/weeks/" + MONDAY).with(TestSignIn.as(alice)))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submittedAt").value("2026-12-11T17:00:00Z"))
                .andExpect(jsonPath("$.days[*].editable").value(contains(false, false, false, false, false, false, false)));
    }

    @Test
    void daysOnOrBeforeTheLockAreLockedAndNotEditable() throws Exception {
        locks.save(new PeriodLock(MONDAY.plusDays(2), dana.getId(), Instant.now())); // through Wednesday

        mvc.perform(get("/api/weeks/" + MONDAY).with(TestSignIn.as(alice)))
                .andExpect(jsonPath("$.lockedThrough").value("2026-12-09"))
                .andExpect(jsonPath("$.days[*].locked").value(contains(true, true, true, false, false, false, false)))
                .andExpect(jsonPath("$.days[*].editable").value(contains(false, false, false, true, true, true, true)));
    }

    @Test
    void aMemberCannotReadSomeoneElsesWeek() throws Exception {
        log(bob, acmeDev, MONDAY, 480, "private");
        mvc.perform(get("/api/weeks/" + MONDAY).param("userId", String.valueOf(bob.getId())).with(TestSignIn.as(alice)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
    }

    @Test
    void anAdminCanReadAnyonesWeekAndSeesWhatTheyCouldFix() throws Exception {
        log(bob, acmeDev, MONDAY, 480, null);
        mvc.perform(get("/api/weeks/" + MONDAY).param("userId", String.valueOf(bob.getId())).with(TestSignIn.as(dana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.person.id").value(bob.getId()))
                .andExpect(jsonPath("$.totalMinutes").value(480))
                .andExpect(jsonPath("$.days[0].editable").value(true));
    }

    @Test
    void anAdminAskingForAnUnknownPersonGets404() throws Exception {
        mvc.perform(get("/api/weeks/" + MONDAY).param("userId", "999999").with(TestSignIn.as(dana)))
                .andExpect(status().isNotFound());
    }

    @Test
    void aWeekMustStartOnMondayAndTheErrorSaysWhichMonday() throws Exception {
        mvc.perform(get("/api/weeks/2026-12-09").with(TestSignIn.as(alice)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("not_a_monday"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("2026-12-07")));
        mvc.perform(get("/api/weeks/not-a-date").with(TestSignIn.as(alice)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("bad_request"));
    }

    @Test
    void signedOutIs401() throws Exception {
        mvc.perform(get("/api/weeks/" + MONDAY)).andExpect(status().isUnauthorized());
    }

    private void log(User who, Task task, LocalDate day, int minutes, String note) {
        entries.save(new TimeEntry(who.getId(), task.getProjectId(), task.getId(), day, minutes, note));
    }
}
