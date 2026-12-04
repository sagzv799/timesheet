package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.sagzv799.timesheet.IntegrationTest;

/**
 * The browser side of sign-in, up to the hand-off to Keycloak. (Signing in for real is checked by hand
 * against the Compose stack; a test Keycloak container isn't worth its startup time here.)
 */
@IntegrationTest
@AutoConfigureMockMvc
class SignInFlowTest {

    @Autowired
    MockMvc mvc;

    @Test
    void loginSendsTheBrowserToThisEnvironmentsProvider() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/oauth2/authorization/keycloak"));
    }

    @Test
    void handOffToKeycloakUsesTheCodeFlowWithPkceStateAndNonce() throws Exception {
        String location = mvc.perform(get("/oauth2/authorization/keycloak"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();

        UriComponents uri = UriComponentsBuilder.fromUriString(location).build();
        assertThat(uri.getScheme() + "://" + uri.getHost() + ":" + uri.getPort() + uri.getPath())
                .as("the browser goes to Keycloak's public address, not the in-Docker one")
                .isEqualTo("http://localhost:8081/realms/timesheet/protocol/openid-connect/auth");

        var params = uri.getQueryParams();
        assertThat(params.getFirst("response_type")).isEqualTo("code");
        assertThat(params.getFirst("client_id")).isEqualTo("timesheet-app");
        assertThat(decode(params.getFirst("scope"))).isEqualTo("openid profile email");
        assertThat(decode(params.getFirst("redirect_uri"))).isEqualTo("http://localhost/login/oauth2/code/keycloak");
        assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(params.getFirst("code_challenge")).isNotBlank();
        assertThat(params.getFirst("state")).isNotBlank();
        assertThat(params.getFirst("nonce")).isNotBlank();
    }

    @Test
    void aCallbackThatDoesntMatchAStartedSignInIsRefused() throws Exception {
        // A forged or replayed callback: no sign-in was started in this browser session.
        mvc.perform(get("/login/oauth2/code/keycloak").param("code", "stolen").param("state", "made-up"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?signin_error=sign_in_failed"));
    }

    @Test
    void apiStillAnswers401WhenSignedOut() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    private static String decode(String value) {
        return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
    }
}
