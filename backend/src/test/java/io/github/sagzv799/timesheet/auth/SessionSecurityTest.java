package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.sagzv799.timesheet.IntegrationTest;

import jakarta.servlet.http.Cookie;

/**
 * CSRF and logout, done the way the browser does it: load a page, read the {@code XSRF-TOKEN} cookie,
 * send it back in the {@code X-XSRF-TOKEN} header. (Spring's {@code csrf()} test helper is avoided on
 * purpose: it swaps in a test token store that stays in the shared MockMvc and stops the real cookie
 * being written for every test after it.)
 */
@IntegrationTest
@AutoConfigureMockMvc
class SessionSecurityTest {

    @Autowired
    MockMvc mvc;

    /** What the page gets on load. */
    Cookie xsrfCookie() throws Exception {
        return mvc.perform(get("/")).andReturn().getResponse().getCookie("XSRF-TOKEN");
    }

    @Nested
    class Csrf {

        @Test
        void anyPageLoadGivesThePageATokenItCanRead() throws Exception {
            Cookie token = xsrfCookie();

            assertThat(token).as("XSRF-TOKEN cookie on first page load").isNotNull();
            assertThat(token.getValue()).isNotBlank();
            assertThat(token.isHttpOnly()).as("the page has to read it").isFalse();
        }

        @Test
        void writeWithoutTheTokenIsRefused() throws Exception {
            mvc.perform(post("/api/anything").with(TestSignIn.member(1))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("csrf"));
        }

        @Test
        void writeWithTheCookieEchoedInTheHeaderGetsThrough() throws Exception {
            Cookie token = xsrfCookie();

            // Past CSRF and authentication; 404 only because the endpoint doesn't exist yet.
            mvc.perform(post("/api/anything").with(TestSignIn.member(1))
                            .cookie(token).header("X-XSRF-TOKEN", token.getValue()))
                    .andExpect(status().isNotFound());
        }

        @Test
        void writeWithAHeaderThatDoesntMatchTheCookieIsRefused() throws Exception {
            Cookie token = xsrfCookie();

            mvc.perform(post("/api/anything").with(TestSignIn.member(1))
                            .cookie(token).header("X-XSRF-TOKEN", "guessed"))
                    .andExpect(status().isForbidden());
        }

        @Test
        void readsDontNeedTheToken() throws Exception {
            mvc.perform(get("/api/anything").with(TestSignIn.member(1))).andExpect(status().isNotFound());
        }
    }

    @Test
    void signedOutApiCallsDontCreateSessions() throws Exception {
        var response = mvc.perform(get("/api/anything")).andExpect(status().isUnauthorized()).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).noneMatch(header -> header.contains("SESSION"));
    }

    @Nested
    class Logout {

        @Test
        void logoutWithoutTheTokenIsRefused() throws Exception {
            // Otherwise any site could log you out with a hidden form.
            mvc.perform(post("/logout").with(TestSignIn.member(1))).andExpect(status().isForbidden());
        }

        @Test
        void logoutSendsThePageToKeycloakToEndThatSessionToo() throws Exception {
            // That our own session row is deleted is checked against the real database in Compose:
            // Spring Session replaces MockMvc's session object, so it can't be observed here.
            Cookie xsrf = xsrfCookie();
            String redirect = mvc.perform(post("/logout").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())
                            .with(oidcLogin().idToken(token -> token.tokenValue("alice-id-token"))))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            String url = com.jayway.jsonpath.JsonPath.read(redirect, "$.redirectUrl");
            var uri = UriComponentsBuilder.fromUriString(url).build();
            assertThat(uri.getScheme() + "://" + uri.getHost() + ":" + uri.getPort() + uri.getPath())
                    .isEqualTo("http://localhost:8081/realms/timesheet/protocol/openid-connect/logout");
            assertThat(uri.getQueryParams().getFirst("id_token_hint")).isEqualTo("alice-id-token");
            assertThat(URLDecoder.decode(uri.getQueryParams().getFirst("post_logout_redirect_uri"), StandardCharsets.UTF_8))
                    .isEqualTo("http://localhost/?signed_out");
        }

        @Test
        void logoutWhenAlreadySignedOutJustGoesHome() throws Exception {
            Cookie xsrf = xsrfCookie();
            mvc.perform(post("/logout").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.redirectUrl").value("http://localhost/?signed_out"));
        }
    }
}
