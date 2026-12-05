package io.github.sagzv799.timesheet.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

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
import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditEntry;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class ProjectApiTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TaskRepository tasks;
    @Autowired AuditLog audit;

    User alice;
    User dana;
    Project acme;
    Task dev;

    @BeforeEach
    void seed() {
        alice = users.save(new User("alice@firm.test", "Alice", "https://issuer.test", "alice"));
        dana = new User("dana@firm.test", "Dana", "https://issuer.test", "dana");
        dana.changeRole(Role.ADMIN);
        users.save(dana);

        acme = projects.save(new Project("ACME", "Website rebuild", "Acme Corp", true));
        dev = tasks.save(new Task(acme.getId(), "Development"));
        tasks.save(new Task(acme.getId(), "Design"));
        Task old = tasks.save(new Task(acme.getId(), "Old task"));
        old.archive(Instant.now());

        Project internal = projects.save(new Project("INTERNAL", "Internal", "Firm", false));
        tasks.save(new Task(internal.getId(), "Training"));

        Project gone = projects.save(new Project("GONE", "Finished", "Old client", true));
        tasks.save(new Task(gone.getId(), "Support"));
        gone.archive(Instant.now());
    }

    @Nested
    class ForEveryone {

        @Test
        void listsActiveProjectsWithTheirActiveTasksSorted() throws Exception {
            mvc.perform(get("/api/projects").with(TestSignIn.as(alice)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].code").value("ACME"))
                    .andExpect(jsonPath("$[0].billable").value(true))
                    .andExpect(jsonPath("$[0].tasks.length()").value(2))
                    .andExpect(jsonPath("$[0].tasks[0].name").value("Design"))
                    .andExpect(jsonPath("$[0].tasks[1].name").value("Development"))
                    .andExpect(jsonPath("$[1].code").value("INTERNAL"))
                    .andExpect(jsonPath("$[1].billable").value(false));
        }

        @Test
        void membersCannotChangeProjects() throws Exception {
            mvc.perform(post("/api/admin/projects").with(TestSignIn.as(alice)).with(TestCsrf.token(mvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"NEW\",\"name\":\"n\",\"client\":\"c\",\"billable\":true}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("forbidden"));
            mvc.perform(get("/api/admin/projects").with(TestSignIn.as(alice))).andExpect(status().isForbidden());
        }
    }

    @Nested
    class Projects {

        @Test
        void adminSeesArchivedOnesToo() throws Exception {
            mvc.perform(get("/api/admin/projects").with(TestSignIn.as(dana)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(3))
                    .andExpect(jsonPath("$[?(@.code == 'GONE')].archived").value(true))
                    .andExpect(jsonPath("$[?(@.code == 'ACME')].tasks.length()").value(3));
        }

        @Test
        void createUpperCasesTheCodeAndIsAudited() throws Exception {
            String location = asAdmin(post("/api/admin/projects"),
                    "{\"code\":\"globex-2\",\"name\":\" Data migration \",\"client\":\"Globex\",\"billable\":true}")
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/admin/projects/")))
                    .andExpect(jsonPath("$.code").value("GLOBEX-2"))
                    .andExpect(jsonPath("$.name").value("Data migration"))
                    .andExpect(jsonPath("$.tasks.length()").value(0))
                    .andReturn().getResponse().getHeader("Location");

            long id = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
            assertThat(audit.historyOf(AuditSubject.PROJECT, id)).singleElement().satisfies(entry -> {
                assertThat(entry.getAction()).isEqualTo(AuditAction.CREATE);
                assertThat(entry.getActorId()).isEqualTo(dana.getId());
            });
        }

        @Test
        void badCodeAndMissingFieldsAreValidationErrors() throws Exception {
            asAdmin(post("/api/admin/projects"), "{\"code\":\"a b\",\"name\":\"\",\"client\":\"c\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("validation"))
                    .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder("billable", "code", "name")));
        }

        @Test
        void duplicateCodeIsAConflictIgnoringCase() throws Exception {
            asAdmin(post("/api/admin/projects"), "{\"code\":\"acme\",\"name\":\"n\",\"client\":\"c\",\"billable\":true}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("duplicate_code"));
        }

        @Test
        void editChangesNameClientAndBillableButNeverTheCode() throws Exception {
            asAdmin(put("/api/admin/projects/" + acme.getId()),
                    "{\"code\":\"HIJACK\",\"name\":\"New site\",\"client\":\"Acme Inc\",\"billable\":false}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("ACME"))
                    .andExpect(jsonPath("$.name").value("New site"))
                    .andExpect(jsonPath("$.billable").value(false));

            AuditEntry update = audit.historyOf(AuditSubject.PROJECT, acme.getId()).getLast();
            assertThat(update.getAction()).isEqualTo(AuditAction.UPDATE);
            assertThat(update.getBeforeJson()).contains("Website rebuild");
            assertThat(update.getAfterJson()).contains("New site");
        }

        @Test
        void archivingHidesItFromThePickerAndUnarchivingBringsItBack() throws Exception {
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/archive"), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.archived").value(true));
            mvc.perform(get("/api/projects").with(TestSignIn.as(alice)))
                    .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("INTERNAL")));

            asAdmin(post("/api/admin/projects/" + acme.getId() + "/unarchive"), null)
                    .andExpect(jsonPath("$.archived").value(false));
            mvc.perform(get("/api/projects").with(TestSignIn.as(alice)))
                    .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("ACME", "INTERNAL")));
        }

        @Test
        void archivingTwiceChangesNothingTheSecondTime() throws Exception {
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/archive"), null).andExpect(status().isOk());
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/archive"), null).andExpect(status().isOk());

            assertThat(audit.historyOf(AuditSubject.PROJECT, acme.getId())).hasSize(1);
        }

        @Test
        void unknownProjectIs404() throws Exception {
            asAdmin(put("/api/admin/projects/999999"), "{\"name\":\"n\",\"client\":\"c\",\"billable\":true}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("not_found"));
        }
    }

    @Nested
    class Tasks {

        @Test
        void addATask() throws Exception {
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/tasks"), "{\"name\":\" Meetings \"}")
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/admin/tasks/")))
                    .andExpect(jsonPath("$.name").value("Meetings"));
            mvc.perform(get("/api/projects").with(TestSignIn.as(alice)))
                    .andExpect(jsonPath("$[0].tasks[*].name")
                            .value(org.hamcrest.Matchers.contains("Design", "Development", "Meetings")));
        }

        @Test
        void taskNamesAreUniquePerProjectIgnoringCase() throws Exception {
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/tasks"), "{\"name\":\"development\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("duplicate_task"));
        }

        @Test
        void renamingToAnotherTasksNameIsRefusedButChangingCaseIsFine() throws Exception {
            asAdmin(put("/api/admin/tasks/" + dev.getId()), "{\"name\":\"Design\"}")
                    .andExpect(status().isConflict());
            asAdmin(put("/api/admin/tasks/" + dev.getId()), "{\"name\":\"DEVELOPMENT\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("DEVELOPMENT"));
        }

        @Test
        void archiveAndUnarchiveATaskAreAudited() throws Exception {
            asAdmin(post("/api/admin/tasks/" + dev.getId() + "/archive"), null)
                    .andExpect(jsonPath("$.archived").value(true));
            asAdmin(post("/api/admin/tasks/" + dev.getId() + "/unarchive"), null)
                    .andExpect(jsonPath("$.archived").value(false));

            assertThat(audit.historyOf(AuditSubject.TASK, dev.getId()))
                    .extracting(AuditEntry::getAction).containsExactly(AuditAction.UPDATE, AuditAction.UPDATE);
        }

        @Test
        void taskForAnUnknownProjectIs404() throws Exception {
            asAdmin(post("/api/admin/projects/999999/tasks"), "{\"name\":\"x\"}")
                    .andExpect(status().isNotFound());
        }

        @Test
        void blankTaskNameIsAValidationError() throws Exception {
            asAdmin(post("/api/admin/projects/" + acme.getId() + "/tasks"), "{\"name\":\"  \"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
        }
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request, String json) throws Exception {
        request.with(TestSignIn.as(dana)).with(TestCsrf.token(mvc));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mvc.perform(request);
    }
}
