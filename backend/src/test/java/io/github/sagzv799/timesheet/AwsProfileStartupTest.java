package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Boots the app the way ECS will: the {@code aws} profile, with the environment variables the task
 * definition provides (stand-in values here). Catches a broken {@code application-aws.yml} before it
 * becomes a container that won't start. The database is the test container, not RDS.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("aws")
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "PUBLIC_URL=https://d111.cloudfront.net",
        "GOOGLE_CLIENT_ID=test-client.apps.googleusercontent.com",
        "GOOGLE_CLIENT_SECRET=test-secret",
        "ALLOWED_EMAILS=you@gmail.com, reviewer@example.com",
        "ADMIN_EMAILS=you@gmail.com",
        "DB_HOST=unused-the-test-container-is-used",
        "DB_OWNER_USERNAME=test",
        "DB_OWNER_PASSWORD=test",
        "APP_DB_PASSWORD=app-role-test-password",
})
class AwsProfileStartupTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void signInGoesToGoogleWithThePublicHttpsReturnAddressAndPkce() throws Exception {
        mvc.perform(get("/login")).andExpect(redirectedUrl("/oauth2/authorization/google"));

        String location = mvc.perform(get("/oauth2/authorization/google")).andReturn().getResponse().getRedirectedUrl();
        var uri = UriComponentsBuilder.fromUriString(location).build();
        var params = uri.getQueryParams();

        assertThat(uri.getHost()).isEqualTo("accounts.google.com");
        assertThat(params.getFirst("client_id")).isEqualTo("test-client.apps.googleusercontent.com");
        assertThat(URLDecoder.decode(params.getFirst("redirect_uri"), StandardCharsets.UTF_8))
                .isEqualTo("https://d111.cloudfront.net/login/oauth2/code/google");
        assertThat(URLDecoder.decode(params.getFirst("scope"), StandardCharsets.UTF_8)).isEqualTo("openid profile email");
        assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
    }

    @Test
    void migrationsRanAndTheAppRoleGotItsLogin() {
        assertThat(jdbc.queryForObject("select max(version::int) from flyway_schema_history where version is not null",
                Integer.class)).isGreaterThanOrEqualTo(3);
        assertThat(jdbc.queryForObject("select rolcanlogin from pg_roles where rolname = 'timesheet_app'", Boolean.class))
                .as("AppRolePasswordCallback ran after migrating").isTrue();
    }
}
