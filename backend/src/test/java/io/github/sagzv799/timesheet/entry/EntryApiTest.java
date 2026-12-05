package io.github.sagzv799.timesheet.entry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import io.github.sagzv799.timesheet.timesheet.Timesheet;
import io.github.sagzv799.timesheet.timesheet.TimesheetRepository;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class EntryApiTest {

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    static final LocalDate LAST_MONDAY = MONDAY.minusWeeks(1);

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired TimeEntryRepository entries;
    @Autowired TimesheetRepository timesheets;
    @Autowired PeriodLockRepository locks;
    @Autowired AuditLog audit;

    User alice;
    User bob;
    User dana;
    Project acme;
    Task dev;
    Task design;
    Task otherProjectTask;
    Project oldProject;
    Task oldProjectTask;
    Task archivedTask;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice", "https://issuer.test", "alice"));
        bob = users.save(new User("bob@firm.test", "Bob", "https://issuer.test", "bob"));
        dana = new User("dana@firm.test", "Dana", "https://issuer.test", "dana");
        dana.changeRole(Role.ADMIN);
        users.save(dana);

        acme = projects.save(new Project("ACME", "Website", "Acme", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
        design = tasks.save(new Task(acme.getId(), "Design"));
        archivedTask = tasks.save(new Task(acme.getId(), "Retired"));
        archivedTask.archive(Instant.now());

        Project other = projects.save(new Project("OTHER", "Other", "Other", true));
        otherProjectTask = tasks.save(new Task(other.getId(), "Support"));

        oldProject = projects.save(new Project("OLD", "Old", "Old", true));
        oldProjectTask = tasks.save(new Task(oldProject.getId(), "Support"));
        oldProject.archive(Instant.now());
    }

    @Nested
    class Create {

        @Test
        void logsTimeRoundedUpAndAuditsIt() throws Exception {
            JsonNode body = read(create(alice, dev, MONDAY, "1:05", " kickoff ")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.minutes").value(75))
                    .andExpect(jsonPath("$.hours").value(1.25))
                    .andExpect(jsonPath("$.note").value("kickoff"))
                    .andExpect(jsonPath("$.userId").value(alice.getId()))
                    .andExpect(jsonPath("$.version").value(0)));

            assertThat(audit.historyOf(AuditSubject.TIME_ENTRY, body.get("id").asLong())).singleElement()
                    .satisfies(a -> {
                        assertThat(a.getAction()).isEqualTo(AuditAction.CREATE);
                        assertThat(a.getActorId()).isEqualTo(alice.getId());
                    });
        }

        @Test
        void unreadableDuration() throws Exception {
            create(alice, dev, MONDAY, "abc", null)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_duration"));
        }

        @Test
        void missingFieldsAreValidationErrors() throws Exception {
            mvc.perform(post("/api/entries").with(TestSignIn.as(alice)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"note\": \"" + "x".repeat(501) + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("validation"))
                    .andExpect(jsonPath("$.errors.length()").value(5)); // date, duration, note, projectId, taskId
        }

        @Test
        void taskMustBelongToTheProject() throws Exception {
            mvc.perform(post("/api/entries").with(TestSignIn.as(alice)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body(acme.getId(), otherProjectTask.getId(), MONDAY, "1", null)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_task"));
        }

        @Test
        void noNewTimeOnAnArchivedProjectOrTask() throws Exception {
            create(alice, oldProjectTask, MONDAY, "1", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("archived"))
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("OLD")));
            create(alice, archivedTask, MONDAY, "1", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("archived"));
        }

        @Test
        void notInASubmittedWeek() throws Exception {
            submit(alice, MONDAY);
            create(alice, dev, MONDAY.plusDays(2), "1", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("week_submitted"));
        }

        @Test
        void notOnOrBeforeTheLockDate() throws Exception {
            lockThrough(LAST_MONDAY.plusDays(6)); // last Sunday
            create(alice, dev, LAST_MONDAY.plusDays(6), "1", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("period_locked"));
            create(alice, dev, MONDAY, "1", null).andExpect(status().isCreated());
        }

        @Test
        void aDayCanHoldExactly24HoursButNotMore() throws Exception {
            create(alice, dev, MONDAY, "20", null).andExpect(status().isCreated());
            create(alice, design, MONDAY, "4:15", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("day_over_24h"))
                    .andExpect(jsonPath("$.alreadyMinutes").value(1200));
            create(alice, design, MONDAY, "4", null).andExpect(status().isCreated());
            // Someone else's day is their own.
            create(bob, dev, MONDAY, "8", null).andExpect(status().isCreated());
        }

        @Test
        void signedOutIs401() throws Exception {
            mvc.perform(post("/api/entries").with(TestCsrf.token(mvc)).contentType(MediaType.APPLICATION_JSON)
                    .content(body(acme.getId(), dev.getId(), MONDAY, "1", null)))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class Update {

        @Test
        void changesTheEntryBumpsTheVersionAndAuditsBeforeAndAfter() throws Exception {
            JsonNode created = read(create(alice, dev, MONDAY, "1", "draft"));
            long id = created.get("id").asLong();

            update(alice, id, 0, design, MONDAY.plusDays(1), "2.5", "final")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.taskId").value(design.getId()))
                    .andExpect(jsonPath("$.date").value("2026-12-08"))
                    .andExpect(jsonPath("$.minutes").value(150))
                    .andExpect(jsonPath("$.version").value(1));

            AuditEntry update = audit.historyOf(AuditSubject.TIME_ENTRY, id).getLast();
            assertThat(update.getAction()).isEqualTo(AuditAction.UPDATE);
            assertThat(update.getBeforeJson()).contains("draft");
            assertThat(update.getAfterJson()).contains("final");
        }

        @Test
        void anOutOfDateCopyIsRefusedNotOverwritten() throws Exception {
            long id = read(create(alice, dev, MONDAY, "1", null)).get("id").asLong();
            update(alice, id, 0, dev, MONDAY, "2", null).andExpect(status().isOk()); // now version 1

            update(alice, id, 0, dev, MONDAY, "3", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("stale"));
            assertThat(entries.findById(id)).get().extracting(TimeEntry::getMinutes).isEqualTo(120);
        }

        @Test
        void someoneElsesEntryDoesNotExistForAMember() throws Exception {
            long id = read(create(alice, dev, MONDAY, "1", null)).get("id").asLong();
            update(bob, id, 0, dev, MONDAY, "2", null)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("not_found"));
        }

        @Test
        void anAdminCanFixSomeoneElsesEntryAndIsTheAuditedActor() throws Exception {
            long id = read(create(alice, dev, MONDAY, "1", null)).get("id").asLong();
            update(dana, id, 0, dev, MONDAY, "1.5", "fixed by admin")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value(alice.getId()));

            assertThat(audit.historyOf(AuditSubject.TIME_ENTRY, id).getLast().getActorId()).isEqualTo(dana.getId());
        }

        @Test
        void butNotInASubmittedWeekEvenAsAdmin() throws Exception {
            long id = read(create(alice, dev, MONDAY, "1", null)).get("id").asLong();
            submit(alice, MONDAY);
            update(dana, id, 0, dev, MONDAY, "2", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("week_submitted"));
        }

        @Test
        void movingIntoOrOutOfASubmittedWeekIsRefused() throws Exception {
            long thisWeek = read(create(alice, dev, MONDAY, "1", null)).get("id").asLong();
            long lastWeek = read(create(alice, dev, LAST_MONDAY, "1", null)).get("id").asLong();
            submit(alice, LAST_MONDAY);

            update(alice, thisWeek, 0, dev, LAST_MONDAY.plusDays(1), "1", null)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("week_submitted"));
            update(alice, lastWeek, 0, dev, MONDAY, "1", null)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("week_submitted"));
        }

        @Test
        void anEntryOnANowArchivedProjectCanStillBeCorrectedButNotMovedOntoOne() throws Exception {
            long id = read(create(alice, dev, MONDAY, "1", "typo")).get("id").asLong();
            acme.archive(Instant.now());
            projects.flush();

            update(alice, id, 0, dev, MONDAY, "1.5", "fixed").andExpect(status().isOk());

            long other = read(create(alice, otherProjectTask, MONDAY, "1", null)).get("id").asLong();
            mvc.perform(put("/api/entries/" + other).with(TestSignIn.as(alice)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(update(acme.getId(), dev.getId(), MONDAY, "1", null, 0)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("archived"));
        }

        @Test
        void theDayCapLeavesOutTheEntryBeingEdited() throws Exception {
            long id = read(create(alice, dev, MONDAY, "24", null)).get("id").asLong();
            update(alice, id, 0, dev, MONDAY, "24", "just the note").andExpect(status().isOk());
        }
    }

    @Nested
    class Delete {

        @Test
        void removesTheRowAndKeepsItsLastStateInTheAuditLog() throws Exception {
            long id = read(create(alice, dev, MONDAY, "2", "gone soon")).get("id").asLong();

            remove(alice, id, 0).andExpect(status().isNoContent());

            assertThat(entries.existsById(id)).isFalse();
            AuditEntry deleted = audit.historyOf(AuditSubject.TIME_ENTRY, id).getLast();
            assertThat(deleted.getAction()).isEqualTo(AuditAction.DELETE);
            assertThat(deleted.getBeforeJson()).contains("gone soon");
            assertThat(deleted.getAfterJson()).isNull();

            remove(alice, id, 0).andExpect(status().isNotFound());
        }

        @Test
        void refusedInALockedPeriodOnAStaleCopyOrForSomeoneElse() throws Exception {
            long id = read(create(alice, dev, MONDAY, "2", null)).get("id").asLong();

            remove(alice, id, 7).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("stale"));
            remove(bob, id, 0).andExpect(status().isNotFound());

            lockThrough(MONDAY);
            remove(alice, id, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("period_locked"));
            assertThat(entries.existsById(id)).isTrue();
        }
    }

    // ---- helpers ----

    private ResultActions create(User who, Task task, LocalDate date, String duration, String note) throws Exception {
        return mvc.perform(post("/api/entries").with(TestSignIn.as(who)).with(TestCsrf.token(mvc))
                .contentType(MediaType.APPLICATION_JSON).content(body(task.getProjectId(), task.getId(), date, duration, note)));
    }

    private ResultActions update(User who, long id, long version, Task task, LocalDate date, String duration, String note)
            throws Exception {
        return mvc.perform(put("/api/entries/" + id).with(TestSignIn.as(who)).with(TestCsrf.token(mvc))
                .contentType(MediaType.APPLICATION_JSON)
                .content(update(task.getProjectId(), task.getId(), date, duration, note, version)));
    }

    private ResultActions remove(User who, long id, long version) throws Exception {
        return mvc.perform(delete("/api/entries/" + id).param("version", String.valueOf(version))
                .with(TestSignIn.as(who)).with(TestCsrf.token(mvc)));
    }

    private String body(long projectId, long taskId, LocalDate date, String duration, String note) {
        var map = new java.util.LinkedHashMap<String, Object>();
        map.put("projectId", projectId);
        map.put("taskId", taskId);
        map.put("date", date.toString());
        map.put("duration", duration);
        map.put("note", note);
        return json.writeValueAsString(map);
    }

    private String update(long projectId, long taskId, LocalDate date, String duration, String note, long version) {
        JsonNode node = json.readTree(body(projectId, taskId, date, duration, note));
        ((tools.jackson.databind.node.ObjectNode) node).put("version", version);
        return json.writeValueAsString(node);
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void submit(User who, LocalDate weekStart) {
        Timesheet week = new Timesheet(who.getId(), weekStart);
        week.submit(Instant.now());
        timesheets.saveAndFlush(week);
    }

    private void lockThrough(LocalDate date) {
        locks.saveAndFlush(new PeriodLock(date, dana.getId(), Instant.now()));
    }
}
