package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import io.github.sagzv799.timesheet.TestcontainersConfiguration;

/**
 * The session cookie as a browser really receives it, from a real server on a random port. MockMvc
 * can't show this: without a real server, Spring Boot builds the cookie from the mock servlet
 * container's defaults instead of our settings.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
class SessionCookieTest {

    @LocalServerPort
    int port;

    @Test
    void sessionCookieIsHiddenFromScriptsAndSentOnlyFromOurOwnPages() throws Exception {
        // Starting a sign-in is the first thing that creates a session.
        HttpResponse<Void> response = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                .send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/oauth2/authorization/keycloak")).build(),
                        HttpResponse.BodyHandlers.discarding());

        String cookie = response.headers().allValues("Set-Cookie").stream()
                .filter(header -> header.startsWith("TIMESHEET_SESSION="))
                .findFirst().orElseThrow(() -> new AssertionError("no session cookie in " + response.headers()));

        assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
        assertThat(cookie).as("plain http locally; the aws profile turns Secure on").doesNotContain("Secure");
    }
}
