package io.github.sagzv799.timesheet.config;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import io.github.sagzv799.timesheet.TestcontainersConfiguration;

/** Uses the stand-in {@code static/index.html} from {@code src/test/resources}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SpaConfigTest {

    @Autowired
    MockMvc mvc;

    @Test
    void rootForwardsToTheApp() throws Exception {
        // Spring's welcome-page handler forwards "/" to index.html; MockMvc records the forward
        // instead of following it, so check the target rather than the body.
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));
    }

    @Test
    void deepLinkFallsBackToTheAppAndIsNotCached() throws Exception {
        mvc.perform(get("/weeks/2026-12-07"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Timesheet test shell")))
                .andExpect(header().string("Cache-Control", containsString("no-cache")));
    }

    @Test
    void hashedAssetsAreCachedForAYear() throws Exception {
        mvc.perform(get("/assets/app-abc123.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")));
    }

    @Test
    void missingFileIsA404NotTheApp() throws Exception {
        mvc.perform(get("/does-not-exist.js")).andExpect(status().isNotFound());
    }

    @Test
    void unknownApiPathNeverReturnsTheApp() throws Exception {
        // Signed out, so security answers first; the point is it is not a 200 HTML page.
        mvc.perform(get("/api/nope")).andExpect(status().isUnauthorized());
    }
}
