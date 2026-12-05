package io.github.sagzv799.timesheet.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.TestCsrf;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.entry.TimeEntry;
import io.github.sagzv799.timesheet.rules.Durations;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/** Every kind of API error comes back in the same shape, and nothing internal leaks. */
@IntegrationTest
@AutoConfigureMockMvc
@Import(ApiErrorsTest.ErrorsController.class)
class ApiErrorsTest {

    @Autowired
    MockMvc mvc;

    @Test
    void notFound() throws Exception {
        problem(get("/api/test-errors/not-found"), 404, "not_found")
                .andExpect(jsonPath("$.detail").value("Time entry not found."))
                .andExpect(jsonPath("$.instance").value("/api/test-errors/not-found"));
    }

    @Test
    void businessRuleConflictCarriesItsOwnCode() throws Exception {
        problem(get("/api/test-errors/conflict"), 409, "week_submitted")
                .andExpect(jsonPath("$.detail").value("This week has been submitted."));
    }

    @Test
    void validationListsEachFieldThatNeedsFixing() throws Exception {
        problem(post("/api/test-errors/validated").with(TestCsrf.token(mvc))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \" \", \"minutes\": 0}"),
                400, "validation")
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].field").value("minutes"))
                .andExpect(jsonPath("$.errors[1].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void malformedJson() throws Exception {
        problem(post("/api/test-errors/validated").with(TestCsrf.token(mvc))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": "),
                400, "malformed_request");
    }

    @Test
    void unreadableDurationGetsTheParsersOwnMessage() throws Exception {
        problem(get("/api/test-errors/duration").param("value", "abc"), 400, "invalid_duration")
                .andExpect(jsonPath("$.detail").value(containsString("Try 1.5, 1:30 or 90m")));
    }

    @Test
    void staleEdit() throws Exception {
        problem(get("/api/test-errors/stale"), 409, "stale")
                .andExpect(jsonPath("$.detail").value(containsString("Someone else changed this")));
    }

    @Test
    void databaseRuleViolationDoesNotNameTablesOrConstraints() throws Exception {
        problem(get("/api/test-errors/integrity"), 409, "conflict")
                .andExpect(content().string(not(containsString("secret_constraint_name"))));
    }

    @Test
    void unexpectedErrorIsA500WithNothingInternalInIt() throws Exception {
        problem(get("/api/test-errors/boom"), 500, "internal")
                .andExpect(content().string(not(containsString("hunter2"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @Test
    void unknownApiPath() throws Exception {
        problem(get("/api/no-such-thing"), 404, "not_found");
    }

    @Test
    void wrongMethod() throws Exception {
        problem(delete("/api/test-errors/not-found").with(TestCsrf.token(mvc)), 405, "method_not_allowed");
    }

    private ResultActions problem(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            int status, String code) throws Exception {
        return mvc.perform(request.with(TestSignIn.member(1)))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    /** Throws each kind of error on demand. Exists only in this test. */
    @RestController
    @RequestMapping("/api/test-errors")
    static class ErrorsController {

        record Body(@NotBlank String name, @Min(1) int minutes) {
        }

        @GetMapping("/not-found")
        void notFound() {
            throw ApiException.notFound("Time entry");
        }

        @GetMapping("/conflict")
        void conflict() {
            throw ApiException.conflict("week_submitted", "This week has been submitted.");
        }

        @PostMapping("/validated")
        void validated(@Valid @RequestBody Body body) {
        }

        @GetMapping("/duration")
        int duration(@RequestParam String value) {
            return Durations.parse(value);
        }

        @GetMapping("/stale")
        void stale() {
            throw new ObjectOptimisticLockingFailureException(TimeEntry.class, 1L);
        }

        @GetMapping("/integrity")
        void integrity() {
            throw new DataIntegrityViolationException("duplicate key violates unique constraint secret_constraint_name");
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("db password is hunter2");
        }
    }
}
