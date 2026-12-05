package io.github.sagzv799.timesheet.timer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.TestCsrf;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.entry.TimeEntryRepository;
import io.github.sagzv799.timesheet.project.Project;
import io.github.sagzv799.timesheet.project.ProjectRepository;
import io.github.sagzv799.timesheet.project.Task;
import io.github.sagzv799.timesheet.project.TaskRepository;
import io.github.sagzv799.timesheet.rules.WeekMath;
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/** The app's clock is UTC. Timers that have "been running" are saved with a start in the past. */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class TimerApiTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimerRepository timers;
    @Autowired TimeEntryRepository entries;
    @Autowired TimesheetRepository timesheets;

    User alice;
    User bob;
    Task dev;
    Task archived;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice", "https://issuer.test", "alice"));
        bob = users.save(new User("bob@firm.test", "Bob", "https://issuer.test", "bob"));
        Project acme = projects.save(new Project("ACME", "Website", "Acme", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
        Project old = projects.save(new Project("OLD", "Finished", "Old client", true));
        archived = tasks.save(new Task(old.getId(), "Support"));
        old.archive(Instant.now());
    }

    @Nested
    class Starting {

        @Test
        void startsAndShowsWhatIsRunningAndSince() throws Exception {
            mvc.perform(get("/api/timer").with(TestSignIn.as(alice))).andExpect(status().isNoContent());

            as(alice, post("/api/timer"), start(dev, "standup"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.projectCode").value("ACME"))
                    .andExpect(jsonPath("$.taskName").value("Development"))
                    .andExpect(jsonPath("$.note").value("standup"))
                    .andExpect(jsonPath("$.startedAt").isNotEmpty())
                    .andExpect(jsonPath("$.now").isNotEmpty());

            mvc.perform(get("/api/timer").with(TestSignIn.as(alice)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.taskId").value(dev.getId()));
            mvc.perform(get("/api/timer").with(TestSignIn.as(bob))).andExpect(status().isNoContent());
        }

        @Test
        void oneAtATime() throws Exception {
            as(alice, post("/api/timer"), start(dev, null)).andExpect(status().isCreated());
            as(alice, post("/api/timer"), start(dev, null))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("timer_running"));
            as(bob, post("/api/timer"), start(dev, null)).andExpect(status().isCreated()); // one each
        }

        @Test
        void notOnAnArchivedProjectOrAMismatchedTask() throws Exception {
            as(alice, post("/api/timer"), start(archived, null))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("archived"));
            as(alice, post("/api/timer"), "{\"projectId\":" + archived.getProjectId() + ",\"taskId\":" + dev.getId() + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_task"));
            assertThat(timers.findById(alice.getId())).isEmpty();
        }
    }

    @Nested
    class Stopping {

        @Test
        void logsTheElapsedTimeRoundedUpTo15MinutesOnTheDayItStarted() throws Exception {
            Instant started = running(alice, Duration.ofMinutes(50));
            LocalDate day = LocalDate.ofInstant(started, ZoneOffset.UTC);

            as(alice, post("/api/timer/stop"), null)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.minutes").value(60))
                    .andExpect(jsonPath("$.date").value(day.toString()))
                    .andExpect(jsonPath("$.taskId").value(dev.getId()))
                    .andExpect(jsonPath("$.note").value("pairing"));

            assertThat(timers.findById(alice.getId())).isEmpty();
            assertThat(entries.sumMinutesOnDay(alice.getId(), day, null)).isEqualTo(60);
        }

        @Test
        void aFewMinutesIsAQuarterOfAnHourNotNothing() throws Exception {
            running(alice, Duration.ofSeconds(20));
            as(alice, post("/api/timer/stop"), "{}").andExpect(jsonPath("$.minutes").value(15));
        }

        @Test
        void bookedOnTheDayTheBrowserSaysItStarted() throws Exception {
            Instant started = running(alice, Duration.ofMinutes(30));
            LocalDate theirDay = LocalDate.ofInstant(started, ZoneOffset.UTC).minusDays(1); // say, in Honolulu
            as(alice, post("/api/timer/stop"), "{\"date\":\"" + theirDay + "\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.date").value(theirDay.toString()));
        }

        @Test
        void butNotAnyDay() throws Exception {
            Instant started = running(alice, Duration.ofMinutes(30));
            as(alice, post("/api/timer/stop"), "{\"date\":\"" + LocalDate.ofInstant(started, ZoneOffset.UTC).minusDays(5) + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("bad_day"));
            assertThat(timers.findById(alice.getId())).isPresent();
        }

        @Test
        void aForgottenTimerCanBeLoggedAsWhatWasReallyWorked() throws Exception {
            running(alice, Duration.ofHours(30));
            as(alice, post("/api/timer/stop"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("timer_too_long"));
            assertThat(timers.findById(alice.getId())).as("still running, nothing lost").isPresent();

            as(alice, post("/api/timer/stop"), "{\"duration\":\"2:30\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.minutes").value(150));
        }

        @Test
        void theUsualRulesApplyAndTheTimerKeepsRunningIfRefused() throws Exception {
            Instant started = running(alice, Duration.ofMinutes(30));
            Timesheet week = new Timesheet(alice.getId(), WeekMath.weekStart(LocalDate.ofInstant(started, ZoneOffset.UTC)));
            week.submit(Instant.now());
            timesheets.saveAndFlush(week);

            as(alice, post("/api/timer/stop"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("week_submitted"));
            assertThat(timers.findById(alice.getId())).isPresent();
        }

        @Test
        void nothingToStop() throws Exception {
            as(alice, post("/api/timer/stop"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("no_timer"));
        }
    }

    @Nested
    class Discarding {

        @Test
        void throwsTheTimerAwayWithoutLoggingAnything() throws Exception {
            Instant started = running(alice, Duration.ofMinutes(40));
            as(alice, delete("/api/timer"), null).andExpect(status().isNoContent());
            assertThat(timers.findById(alice.getId())).isEmpty();
            assertThat(entries.sumMinutesOnDay(alice.getId(), LocalDate.ofInstant(started, ZoneOffset.UTC), null)).isZero();

            as(alice, delete("/api/timer"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("no_timer"));
        }

        @Test
        void onlyYourOwn() throws Exception {
            running(alice, Duration.ofMinutes(40));
            as(bob, delete("/api/timer"), null).andExpect(status().isConflict());
            assertThat(timers.findById(alice.getId())).isPresent();
        }
    }

    @Test
    void signedOutCallersGetNothing() throws Exception {
        mvc.perform(get("/api/timer")).andExpect(status().isUnauthorized());
    }

    private Instant running(User who, Duration forHowLong) {
        Instant started = Instant.now().minus(forHowLong);
        timers.saveAndFlush(new Timer(who.getId(), dev.getProjectId(), dev.getId(), "pairing", started));
        return started;
    }

    private static String start(Task task, String note) {
        return "{\"projectId\":" + task.getProjectId() + ",\"taskId\":" + task.getId()
                + (note == null ? "" : ",\"note\":\"" + note + "\"") + "}";
    }

    private ResultActions as(User who, MockHttpServletRequestBuilder request, String json) throws Exception {
        request.with(TestSignIn.as(who)).with(TestCsrf.token(mvc));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mvc.perform(request);
    }
}
