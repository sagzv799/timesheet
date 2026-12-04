package io.github.sagzv799.timesheet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import io.github.sagzv799.timesheet.auth.TestSignIn;

import jakarta.servlet.http.Cookie;

/**
 * Boots the app the way ECS will: the {@code aws} profile, with the environment variables the task
 * definition provides (stand-in values here). Catches a broken {@code application-aws.yml} before it
 * becomes a container that won't start. The database is the test container, not RDS; nothing calls
 * Cognito.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("aws")
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "PUBLIC_URL=https://d111.cloudfront.net",
        "COGNITO_DOMAIN=https://timesheet-123.auth.us-east-1.amazoncognito.com",
        "COGNITO_ISSUER=https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123",
        "COGNITO_CLIENT_ID=test-client-id",
        "COGNITO_CLIENT_SECRET=test-client-secret",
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
    void signInGoesToCognitoWithThePublicHttpsReturnAddressAndPkce() throws Exception {
        mvc.perform(get("/login")).andExpect(redirectedUrl("/oauth2/authorization/cognito"));

        String location = mvc.perform(get("/oauth2/authorization/cognito")).andReturn().getResponse().getRedirectedUrl();
        var uri = UriComponentsBuilder.fromUriString(location).build();
        var params = uri.getQueryParams();

        assertThat(uri.getScheme() + "://" + uri.getHost() + uri.getPath())
                .isEqualTo("https://timesheet-123.auth.us-east-1.amazoncognito.com/oauth2/authorize");
        assertThat(params.getFirst("client_id")).isEqualTo("test-client-id");
        assertThat(URLDecoder.decode(params.getFirst("redirect_uri"), StandardCharsets.UTF_8))
                .isEqualTo("https://d111.cloudfront.net/login/oauth2/code/cognito");
        assertThat(URLDecoder.decode(params.getFirst("scope"), StandardCharsets.UTF_8)).isEqualTo("openid email profile");
        assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
    }

    @Test
    void signingOutEndsTheCognitoSessionAndComesBack() throws Exception {
        Cookie xsrf = mvc.perform(get("/")).andReturn().getResponse().getCookie("XSRF-TOKEN");

        String body = mvc.perform(post("/logout").with(TestSignIn.member(1))
                        .cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
                .andReturn().getResponse().getContentAsString();
        String url = com.jayway.jsonpath.JsonPath.read(body, "$.redirectUrl");
        var uri = UriComponentsBuilder.fromUriString(url).build();

        assertThat(uri.getHost() + uri.getPath()).isEqualTo("timesheet-123.auth.us-east-1.amazoncognito.com/logout");
        assertThat(uri.getQueryParams().getFirst("client_id")).isEqualTo("test-client-id");
        // Cognito only accepts this if it exactly matches a logout URL configured on the app client.
        assertThat(URLDecoder.decode(uri.getQueryParams().getFirst("logout_uri"), StandardCharsets.UTF_8))
                .isEqualTo("https://d111.cloudfront.net/?signed_out");
    }

    @Test
    void migrationsRanAndTheAppRoleGotItsLogin() {
        assertThat(jdbc.queryForObject("select max(version::int) from flyway_schema_history where version is not null",
                Integer.class)).isGreaterThanOrEqualTo(3);
        assertThat(jdbc.queryForObject("select rolcanlogin from pg_roles where rolname = 'timesheet_app'", Boolean.class))
                .as("AppRolePasswordCallback ran after migrating").isTrue();
    }
}
