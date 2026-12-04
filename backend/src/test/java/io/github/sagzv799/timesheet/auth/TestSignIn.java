package io.github.sagzv799.timesheet.auth;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import java.time.Instant;

import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;

/**
 * Signs a MockMvc request in as a real {@link AppUser}, exactly what a session holds after sign-in.
 * Use {@link #as(User)} with a user saved in the test database, so ids line up with foreign keys.
 */
public final class TestSignIn {

    static final String ISSUER = "http://localhost:8081/realms/timesheet";

    private TestSignIn() {
    }

    /** Signed in as this (saved) user, with their role. */
    public static RequestPostProcessor as(User user) {
        AppUser principal = new AppUser(new DefaultOidcUser(java.util.List.of(), idToken(user), "sub"), user);
        return authentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "keycloak"));
    }

    /** A member who doesn't need to exist in the database (for tests that never touch data). */
    public static RequestPostProcessor member(long id) {
        return as(unsaved(id, "member" + id + "@firm.test", Role.MEMBER));
    }

    /** An admin who doesn't need to exist in the database. */
    public static RequestPostProcessor admin(long id) {
        return as(unsaved(id, "admin" + id + "@firm.test", Role.ADMIN));
    }

    private static User unsaved(long id, String email, Role role) {
        User user = new User(email, "Test " + role.name().toLowerCase() + " " + id, ISSUER, "sub-" + id);
        user.changeRole(role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static OidcIdToken idToken(User user) {
        Instant now = Instant.now();
        return OidcIdToken.withTokenValue("id-token-" + user.getId())
                .issuer(user.getOidcIssuer())
                .subject(user.getOidcSubject())
                .claim("email", user.getEmail())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();
    }
}
