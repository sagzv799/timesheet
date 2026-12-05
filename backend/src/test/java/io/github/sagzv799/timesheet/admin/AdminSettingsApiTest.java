package io.github.sagzv799.timesheet.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
class AdminSettingsApiTest {

    static final LocalDate TODAY = LocalDate.now();

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired PeriodLockRepository locks;
    @Autowired AuditLog audit;
    @Autowired FindByIndexNameSessionRepository<? extends Session> sessions;

    User alice;
    User bob;
    User dana;
    Task dev;

    @BeforeEach
    void seed() {
        // Unique sign-in identities: sessions are written outside the test's transaction.
        alice = users.save(new User("alice@firm.test", "Alice Martin", "https://issuer.test", "alice-" + UUID.randomUUID()));
        bob = users.save(new User("bob@firm.test", "Bob Okafor", "https://issuer.test", "bob-" + UUID.randomUUID()));
        dana = new User("dana@firm.test", "Dana Reyes", "https://issuer.test", "dana-" + UUID.randomUUID());
        dana.changeRole(Role.ADMIN);
        users.save(dana);
        Project acme = projects.save(new Project("ACME", "Website", "Acme", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
    }

    @Nested
    class LockDate {

        @Test
        void noLockToStartWith() throws Exception {
            mvc.perform(get("/api/admin/lock").with(TestSignIn.as(dana)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.lockedThrough").value(nullValue()));
        }

        @Test
        void closingTheBooksStopsChangesOnOrBeforeTheDateAndIsAudited() throws Exception {
            LocalDate through = TODAY.minusDays(10);
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + through + "\",\"reason\":\"November invoiced\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.lockedThrough").value(through.toString()))
                    .andExpect(jsonPath("$.lockedBy").value("Dana Reyes"))
                    .andExpect(jsonPath("$.lockedAt").isNotEmpty());

            logTime(alice, through).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("period_locked"));
            logTime(alice, through.plusDays(1)).andExpect(status().isCreated());

            AuditEntry entry = audit.historyOf(AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID).getLast();
            assertThat(entry.getAction()).isEqualTo(AuditAction.LOCK);
            assertThat(entry.getActorId()).isEqualTo(dana.getId());
            assertThat(entry.getBeforeJson()).isNull();
            assertThat(entry.getAfterJson()).contains(through.toString()).contains("November invoiced");
        }

        @Test
        void theDateCanMoveEitherWayAndEachMoveIsAudited() throws Exception {
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + TODAY.minusDays(3) + "\"}").andExpect(status().isOk());
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + TODAY.minusDays(20) + "\",\"reason\":\"fix Bob's week\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.lockedThrough").value(TODAY.minusDays(20).toString()));

            assertThat(audit.historyOf(AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID)).hasSize(2).last()
                    .satisfies(e -> {
                        assertThat(e.getBeforeJson()).contains(TODAY.minusDays(3).toString());
                        assertThat(e.getAfterJson()).contains("fix Bob's week");
                    });
            assertThat(locks.findAll()).hasSize(1);
        }

        @Test
        void settingTheSameDateAgainChangesNothing() throws Exception {
            String body = "{\"lockedThrough\":\"" + TODAY.minusDays(3) + "\"}";
            asAdmin(put("/api/admin/lock"), body).andExpect(status().isOk());
            asAdmin(put("/api/admin/lock"), body).andExpect(status().isOk());
            assertThat(audit.historyOf(AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID)).hasSize(1);
        }

        @Test
        void todayIsFineButNotTheFuture() throws Exception {
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + TODAY.plusDays(1) + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("lock_in_future"));
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + TODAY + "\"}").andExpect(status().isOk());
        }

        @Test
        void aDateIsRequired() throws Exception {
            asAdmin(put("/api/admin/lock"), "{}").andExpect(status().isBadRequest());
        }

        @Test
        void clearingReopensEverythingAndIsAudited() throws Exception {
            asAdmin(put("/api/admin/lock"), "{\"lockedThrough\":\"" + TODAY.minusDays(3) + "\"}").andExpect(status().isOk());
            asAdmin(delete("/api/admin/lock").param("reason", "wrong month"), null).andExpect(status().isNoContent());

            mvc.perform(get("/api/admin/lock").with(TestSignIn.as(dana)))
                    .andExpect(jsonPath("$.lockedThrough").value(nullValue()));
            logTime(alice, TODAY.minusDays(3)).andExpect(status().isCreated());
            AuditEntry cleared = audit.historyOf(AuditSubject.PERIOD_LOCK, (long) PeriodLock.SINGLETON_ID).getLast();
            assertThat(cleared.getAction()).isEqualTo(AuditAction.DELETE);
            assertThat(cleared.getAfterJson()).contains("wrong month");

            asAdmin(delete("/api/admin/lock"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("not_locked"));
        }

        @Test
        void membersCannotTouchIt() throws Exception {
            mvc.perform(get("/api/admin/lock").with(TestSignIn.as(alice))).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/lock").with(TestSignIn.as(alice)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"lockedThrough\":\"" + TODAY + "\"}"))
                    .andExpect(status().isForbidden());
            assertThat(locks.findAll()).isEmpty();
        }
    }

    @Nested
    class People {

        @Test
        void everyoneSortedByName() throws Exception {
            bob.deactivate();
            mvc.perform(get("/api/admin/people").with(TestSignIn.as(dana)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[*].name").value(contains("Alice Martin", "Bob Okafor", "Dana Reyes")))
                    .andExpect(jsonPath("$[1].active").value(false))
                    .andExpect(jsonPath("$[2].role").value("ADMIN"))
                    .andExpect(jsonPath("$[0].email").value("alice@firm.test"));
        }

        @Test
        void promotingSomeoneIsAuditedAndSignsThemOut() throws Exception {
            String sessionId = openSessionFor(alice);
            try {
                asAdmin(put("/api/admin/people/" + alice.getId() + "/role"), "{\"role\":\"ADMIN\"}")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.role").value("ADMIN"));

                assertThat(users.findById(alice.getId()).orElseThrow().getRole()).isEqualTo(Role.ADMIN);
                assertThat(sessions.findById(sessionId)).as("her session, signed in as a member").isNull();
                assertThat(audit.historyOf(AuditSubject.USER, alice.getId())).singleElement().satisfies(e -> {
                    assertThat(e.getAction()).isEqualTo(AuditAction.UPDATE);
                    assertThat(e.getActorId()).isEqualTo(dana.getId());
                    assertThat(e.getBeforeJson()).contains("MEMBER");
                    assertThat(e.getAfterJson()).contains("ADMIN");
                });
            } finally {
                sessions.deleteById(sessionId);
            }
        }

        @Test
        void deactivatingSomeoneSignsThemOutAndActivatingLetsThemBackIn() throws Exception {
            String bobs = openSessionFor(bob);
            String alices = openSessionFor(alice);
            try {
                asAdmin(post("/api/admin/people/" + bob.getId() + "/deactivate"), null)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.active").value(false));
                assertThat(sessions.findById(bobs)).isNull();
                assertThat(sessions.findById(alices)).as("nobody else is signed out").isNotNull();

                asAdmin(post("/api/admin/people/" + bob.getId() + "/activate"), null)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.active").value(true));
                assertThat(audit.historyOf(AuditSubject.USER, bob.getId())).hasSize(2);
            } finally {
                sessions.deleteById(bobs);
                sessions.deleteById(alices);
            }
        }

        @Test
        void aChangeThatChangesNothingIsNotAudited() throws Exception {
            asAdmin(put("/api/admin/people/" + alice.getId() + "/role"), "{\"role\":\"MEMBER\"}").andExpect(status().isOk());
            asAdmin(post("/api/admin/people/" + alice.getId() + "/activate"), null).andExpect(status().isOk());
            assertThat(audit.historyOf(AuditSubject.USER, alice.getId())).isEmpty();
        }

        @Test
        void adminsCannotChangeThemselves() throws Exception {
            asAdmin(put("/api/admin/people/" + dana.getId() + "/role"), "{\"role\":\"MEMBER\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("cannot_change_yourself"));
            asAdmin(post("/api/admin/people/" + dana.getId() + "/deactivate"), null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("cannot_change_yourself"));
            assertThat(users.findById(dana.getId()).orElseThrow().getRole()).isEqualTo(Role.ADMIN);
        }

        @Test
        void unknownPeopleAndRolesAreRefused() throws Exception {
            asAdmin(post("/api/admin/people/999999/deactivate"), null).andExpect(status().isNotFound());
            asAdmin(put("/api/admin/people/" + alice.getId() + "/role"), "{\"role\":\"OWNER\"}").andExpect(status().isBadRequest());
            asAdmin(put("/api/admin/people/" + alice.getId() + "/role"), "{}").andExpect(status().isBadRequest());
        }

        @Test
        void membersCannotTouchIt() throws Exception {
            mvc.perform(get("/api/admin/people").with(TestSignIn.as(alice))).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/people/" + bob.getId() + "/deactivate").with(TestSignIn.as(alice)).with(TestCsrf.token(mvc)))
                    .andExpect(status().isForbidden());
            assertThat(users.findById(bob.getId()).orElseThrow().isActive()).isTrue();
        }
    }

    private String openSessionFor(User user) {
        @SuppressWarnings("unchecked")
        var repo = (FindByIndexNameSessionRepository<Session>) sessions;
        Session session = repo.createSession();
        session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, user.getOidcSubject());
        repo.save(session);
        assertThat(repo.findByPrincipalName(user.getOidcSubject())).containsKey(session.getId());
        return session.getId();
    }

    private ResultActions logTime(User who, LocalDate day) throws Exception {
        return mvc.perform(post("/api/entries").with(TestSignIn.as(who)).with(TestCsrf.token(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectId\":" + dev.getProjectId() + ",\"taskId\":" + dev.getId() + ",\"date\":\"" + day + "\",\"duration\":\"1\"}"));
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request, String json) throws Exception {
        request.with(TestSignIn.as(dana)).with(TestCsrf.token(mvc));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mvc.perform(request);
    }
}
