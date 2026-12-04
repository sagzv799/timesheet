package io.github.sagzv799.timesheet.me;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.auth.TestSignIn;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class MeAndRoutesTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;

    @Test
    void signedOutIsA401ProblemTellingThePageToSignIn() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("signed_out"))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.instance").value("/api/me"));
    }

    @Test
    void memberSeesThemselves() throws Exception {
        User alice = users.save(new User("alice@firm.test", "Alice Martin", "https://issuer.test", "alice-sub"));

        mvc.perform(get("/api/me").with(TestSignIn.as(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alice.getId()))
                .andExpect(jsonPath("$.name").value("Alice Martin"))
                .andExpect(jsonPath("$.email").value("alice@firm.test"))
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.admin").value(false));
    }

    @Test
    void adminIsFlaggedAsAdmin() throws Exception {
        User dana = new User("dana@firm.test", "Dana Reyes", "https://issuer.test", "dana-sub");
        dana.changeRole(Role.ADMIN);
        users.save(dana);

        mvc.perform(get("/api/me").with(TestSignIn.as(dana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.admin").value(true));
    }

    @Test
    void memberIsKeptOutOfAdminRoutes() throws Exception {
        mvc.perform(get("/api/admin/anything").with(TestSignIn.member(1)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("forbidden"));
    }

    @Test
    void adminGetsPastTheAdminRule() throws Exception {
        // 404 only because no admin endpoint exists yet; the point is it isn't 403.
        mvc.perform(get("/api/admin/anything").with(TestSignIn.admin(2))).andExpect(status().isNotFound());
    }

    @Test
    void actuatorBeyondHealthIsAdminOnly() throws Exception {
        mvc.perform(get("/actuator/info").with(TestSignIn.member(1))).andExpect(status().isOk()); // public, like health
        mvc.perform(get("/actuator/env").with(TestSignIn.member(1))).andExpect(status().isForbidden());
    }

    @Test
    void aSessionWithoutOurUserIsNotLetIntoTheApi() throws Exception {
        // A signed-in principal that isn't an AppUser (e.g. a session from older code) has no member role.
        mvc.perform(get("/api/me").with(oidcLogin())).andExpect(status().isForbidden());
    }
}
