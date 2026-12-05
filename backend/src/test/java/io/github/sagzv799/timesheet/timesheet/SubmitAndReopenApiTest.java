package io.github.sagzv799.timesheet.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.TestCsrf;
import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditEntry;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.auth.TestSignIn;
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
class SubmitAndReopenApiTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimesheetRepository timesheets;
    @Autowired PeriodLockRepository locks;
    @Autowired AuditLog audit;

    User alice;
    User dana;
    Task dev;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice", "https://issuer.test", "alice"));
        dana = new User("dana@firm.test", "Dana", "https://issuer.test", "dana");
        dana.changeRole(Role.ADMIN);
        users.save(dana);
        Project acme = projects.save(new Project("ACME", "Website", "Acme", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
    }

    @Nested
    class Submit {

        @Test
        void submittingFreezesTheWeekAndIsAudited() throws Exception {
            logTime(alice, MONDAY, "8").andExpect(status().isCreated());

            submit(alice, MONDAY)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUBMITTED"))
                    .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                    .andExpect(jsonPath("$.totalMinutes").value(480))
                    .andExpect(jsonPath("$.days[*].editable").value(contains(false, false, false, false, false, false, false)));

            long id = timesheets.findByUserIdAndWeekStart(alice.getId(), MONDAY).orElseThrow().getId();
            assertThat(audit.historyOf(AuditSubject.TIMESHEET, id)).singleElement().satisfies(a -> {
                assertThat(a.getAction()).isEqualTo(AuditAction.SUBMIT);
                assertThat(a.getActorId()).isEqualTo(alice.getId());
            });

            logTime(alice, MONDAY.plusDays(1), "1")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("week_submitted"));
        }

        @Test
        void anEmptyWeekCanBeSubmitted() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"));
        }

        @Test
        void submittingTwiceIsAConflict() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk());
            submit(alice, MONDAY)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("already_submitted"));
        }

        @Test
        void weeksStartOnMonday() throws Exception {
            submit(alice, MONDAY.plusDays(1))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("not_a_monday"));
        }

        @Test
        void submittingNeedsTheCsrfToken() throws Exception {
            mvc.perform(post("/api/weeks/" + MONDAY + "/submit").with(TestSignIn.as(alice)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("csrf"));
        }
    }

    @Nested
    class Reopen {

        @Test
        void adminReopensWithAReasonAndTheOwnerCanEditAndResubmit() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk());

            reopen(dana, alice, MONDAY, "Forgot Friday's client call")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.reopenedAt").isNotEmpty())
                    .andExpect(jsonPath("$.person.id").value(alice.getId()));

            long id = timesheets.findByUserIdAndWeekStart(alice.getId(), MONDAY).orElseThrow().getId();
            AuditEntry reopened = audit.historyOf(AuditSubject.TIMESHEET, id).getLast();
            assertThat(reopened.getAction()).isEqualTo(AuditAction.REOPEN);
            assertThat(reopened.getActorId()).isEqualTo(dana.getId());
            assertThat(reopened.getAfterJson()).contains("Forgot Friday's client call");

            logTime(alice, MONDAY.plusDays(4), "1").andExpect(status().isCreated());
            submit(alice, MONDAY).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"));
            assertThat(audit.historyOf(AuditSubject.TIMESHEET, id)).extracting(AuditEntry::getAction)
                    .containsExactly(AuditAction.SUBMIT, AuditAction.REOPEN, AuditAction.SUBMIT);
        }

        @Test
        void membersCannotReopen() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk());
            reopen(alice, alice, MONDAY, "please")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("forbidden"));
        }

        @Test
        void aReasonIsRequired() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk());
            reopen(dana, alice, MONDAY, "  ")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("reason"));
        }

        @Test
        void aWeekThatIsntSubmittedHasNothingToReopen() throws Exception {
            reopen(dana, alice, MONDAY, "why not")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("not_submitted"));
        }

        @Test
        void aWeekEntirelyInTheClosedPeriodIsntReopenedButAPartlyClosedOneIs() throws Exception {
            submit(alice, MONDAY).andExpect(status().isOk());

            locks.saveAndFlush(new PeriodLock(MONDAY.plusDays(6), dana.getId(), Instant.now())); // through Sunday
            reopen(dana, alice, MONDAY, "late correction")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("period_locked"));

            locks.current().orElseThrow().moveTo(MONDAY.plusDays(2), dana.getId(), Instant.now()); // through Wednesday
            locks.flush();
            reopen(dana, alice, MONDAY, "late correction")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.days[*].editable").value(contains(false, false, false, true, true, true, true)));
        }

        @Test
        void unknownPersonIs404() throws Exception {
            mvc.perform(post("/api/admin/weeks/" + MONDAY + "/reopen").param("userId", "999999")
                            .with(TestSignIn.as(dana)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    // ---- helpers ----

    private ResultActions submit(User who, LocalDate weekStart) throws Exception {
        return mvc.perform(post("/api/weeks/" + weekStart + "/submit").with(TestSignIn.as(who)).with(TestCsrf.token(mvc)));
    }

    private ResultActions reopen(User admin, User owner, LocalDate weekStart, String reason) throws Exception {
        return mvc.perform(post("/api/admin/weeks/" + weekStart + "/reopen").param("userId", String.valueOf(owner.getId()))
                .with(TestSignIn.as(admin)).with(TestCsrf.token(mvc))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
    }

    private ResultActions logTime(User who, LocalDate day, String duration) throws Exception {
        return mvc.perform(post("/api/entries").with(TestSignIn.as(who)).with(TestCsrf.token(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectId\":" + dev.getProjectId() + ",\"taskId\":" + dev.getId()
                        + ",\"date\":\"" + day + "\",\"duration\":\"" + duration + "\"}"));
    }
}
