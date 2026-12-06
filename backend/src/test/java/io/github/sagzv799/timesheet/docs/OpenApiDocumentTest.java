package io.github.sagzv799.timesheet.docs;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import io.github.sagzv799.timesheet.IntegrationTest;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import io.github.sagzv799.timesheet.auth.TestSignIn;

/** The API describes itself at /api/docs/openapi.json (Swagger UI at /api/docs), for signed-in people only. */
@IntegrationTest
@AutoConfigureMockMvc
class OpenApiDocumentTest {

    /** A copy kept in the repository, so the spec can be read on GitHub without running the app. */
    static final Path COMMITTED_COPY = Path.of("../docs/openapi.json");

    @Autowired MockMvc mvc;

    @Test
    void describesEveryEndpointWithItsSummaryAndSuccessStatus() throws Exception {
        document()
                .andExpect(jsonPath("$.openapi").value(startsWith("3.")))
                .andExpect(jsonPath("$.info.title").value("Timesheet API"))
                .andExpect(jsonPath("$.paths.length()").value(24))
                .andExpect(jsonPath("$.paths['/api/entries'].post.summary").value("Log time"))
                .andExpect(jsonPath("$.paths['/api/entries'].post.responses", hasKey("201")))
                .andExpect(jsonPath("$.paths['/api/entries/{id}'].delete.responses", hasKey("204")))
                .andExpect(jsonPath("$.paths['/api/timer'].get.responses", hasKey("204")))
                .andExpect(jsonPath("$.paths['/api/admin/export.csv'].get.responses['200'].content", hasKey("text/csv")))
                .andExpect(jsonPath("$.paths['/api/weeks/{weekStart}/submit'].post.tags").value(hasItem("Weeks")));
    }

    @Test
    void everyErrorIsTheSharedProblemShape() throws Exception {
        document()
                .andExpect(jsonPath("$.components.schemas.Problem.required").value(hasItem("code")))
                .andExpect(jsonPath("$.paths['/api/entries'].post.responses['409'].content['application/problem+json'].schema.$ref")
                        .value("#/components/schemas/Problem"))
                .andExpect(jsonPath("$.paths['/api/entries/{id}'].put.responses", hasKey("404")))
                // Nothing to get wrong in a request with no input: no 400 listed.
                .andExpect(jsonPath("$.paths['/api/me'].get.responses", not(hasKey("400"))));
    }

    @Test
    void writesNeedTheCsrfHeaderAndEverythingNeedsTheSession() throws Exception {
        document()
                .andExpect(jsonPath("$.components.securitySchemes.session.in").value("cookie"))
                .andExpect(jsonPath("$.components.securitySchemes.csrf.name").value("X-XSRF-TOKEN"))
                .andExpect(jsonPath("$.security[0]", hasKey("session")))
                .andExpect(jsonPath("$.paths['/api/entries'].post.security[0]", hasKey("csrf")))
                .andExpect(jsonPath("$.paths['/api/me'].get.security").doesNotExist());
    }

    @Test
    void swaggerUiIsThereForSignedInPeople() throws Exception {
        mvc.perform(get("/api/docs").with(TestSignIn.member(1)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/api/swagger-ui/index.html"));
        mvc.perform(get("/api/swagger-ui/index.html").with(TestSignIn.member(1))).andExpect(status().isOk());
    }

    @Test
    void signedOutPeopleGetNoneOfIt() throws Exception {
        mvc.perform(get("/api/docs/openapi.json")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/docs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/swagger-ui/index.html")).andExpect(status().isUnauthorized());
    }

    /**
     * Refresh it with {@code ./mvnw test -DskipFrontend -Dtest=OpenApiDocumentTest -Dopenapi.write=true}
     * after changing the API.
     */
    @Test
    void theCommittedCopyIsUpToDate() throws Exception {
        String pretty = canonical(document().andReturn().getResponse().getContentAsString());
        if (Boolean.getBoolean("openapi.write")) {
            Files.writeString(COMMITTED_COPY, pretty);
        }
        assertThat(Files.readString(COMMITTED_COPY))
                .as("docs/openapi.json is out of date. Refresh it with: "
                        + "./mvnw test -DskipFrontend -Dtest=OpenApiDocumentTest -Dopenapi.write=true")
                .isEqualTo(pretty);
    }

    /** Keys sorted, tags sorted by name, indented: the same text whatever order things were generated in. */
    @SuppressWarnings("unchecked")
    private static String canonical(String document) {
        JsonMapper sorted = JsonMapper.builder()
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .enable(SerializationFeature.INDENT_OUTPUT)
                .build();
        Map<String, Object> tree = sorted.readValue(document, Map.class);
        List<Map<String, Object>> tags = (List<Map<String, Object>>) tree.get("tags");
        if (tags != null) {
            tags.sort(Comparator.comparing(tag -> String.valueOf(tag.get("name"))));
        }
        return sorted.writeValueAsString(tree) + "\n";
    }

    private ResultActions document() throws Exception {
        return mvc.perform(get("/api/docs/openapi.json").with(TestSignIn.member(1))).andExpect(status().isOk());
    }
}
