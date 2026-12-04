package io.github.sagzv799.timesheet.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.sagzv799.timesheet.IntegrationTest;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

class PublicUrlTest {

    @Nested
    class Filter {

        @Test
        void requestLooksLikeItCameInOverHttpsAtThePublicAddress() throws Exception {
            // What actually arrives in AWS: plain HTTP, addressed to the load balancer.
            var request = new MockHttpServletRequest("GET", "/api/me");
            request.setScheme("http");
            request.setServerName("timesheet-123.us-east-1.elb.amazonaws.com");
            request.setServerPort(80);
            request.addHeader("X-Forwarded-Proto", "http");

            AtomicReference<HttpServletRequest> seen = new AtomicReference<>();
            new PublicUrlFilter("https://d111.cloudfront.net").doFilter(request, new MockHttpServletResponse(),
                    new MockFilterChain() {
                        @Override
                        public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                            seen.set((HttpServletRequest) req);
                        }
                    });

            HttpServletRequest app = seen.get();
            assertThat(app.getScheme()).isEqualTo("https");
            assertThat(app.getServerName()).isEqualTo("d111.cloudfront.net");
            assertThat(app.getServerPort()).isEqualTo(443);
            assertThat(app.isSecure()).isTrue();
            assertThat(app.getRequestURL()).hasToString("https://d111.cloudfront.net/api/me");
        }

        @Test
        void aNonDefaultPortIsKept() throws Exception {
            AtomicReference<HttpServletRequest> seen = new AtomicReference<>();
            new PublicUrlFilter("https://example.test:8443").doFilter(new MockHttpServletRequest("GET", "/x"),
                    new MockHttpServletResponse(), new MockFilterChain() {
                        @Override
                        public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                            seen.set((HttpServletRequest) req);
                        }
                    });
            assertThat(seen.get().getRequestURL()).hasToString("https://example.test:8443/x");
        }

        @Test
        void aRelativeOrMissingAddressFailsAtStartup() {
            assertThatThrownBy(() -> new PublicUrlFilter("d111.cloudfront.net")).isInstanceOf(IllegalStateException.class);
        }
    }

    /** The whole app with a public URL configured, as in AWS. Its own Spring context. */
    @Nested
    @IntegrationTest
    @AutoConfigureMockMvc
    @TestPropertySource(properties = {
            "app.public-url=https://d111.cloudfront.net",
            "server.forward-headers-strategy=none",
    })
    class InTheApp {

        @Autowired
        MockMvc mvc;

        @Test
        void signInAsksTheProviderToReturnToThePublicHttpsAddress() throws Exception {
            String location = mvc.perform(get("/oauth2/authorization/keycloak")
                            .header("Host", "timesheet-123.us-east-1.elb.amazonaws.com")
                            .header("X-Forwarded-Proto", "http"))
                    .andReturn().getResponse().getRedirectedUrl();

            String redirectUri = UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("redirect_uri");
            assertThat(URLDecoder.decode(redirectUri, StandardCharsets.UTF_8))
                    .isEqualTo("https://d111.cloudfront.net/login/oauth2/code/keycloak");
        }

        @Test
        void aForgedForwardedHeaderCannotMoveTheApp() throws Exception {
            String location = mvc.perform(get("/oauth2/authorization/keycloak")
                            .header("X-Forwarded-Host", "evil.test")
                            .header("Forwarded", "host=evil.test;proto=https"))
                    .andReturn().getResponse().getRedirectedUrl();

            assertThat(location).doesNotContain("evil.test");
        }

        @Test
        void signingOutComesBackToThePublicAddress() throws Exception {
            Cookie xsrf = mvc.perform(get("/")).andReturn().getResponse().getCookie("XSRF-TOKEN");
            mvc.perform(post("/logout").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                    .andExpect(jsonPath("$.redirectUrl").value("https://d111.cloudfront.net/?signed_out"));
        }
    }
}
