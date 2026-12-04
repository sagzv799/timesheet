package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.util.ReflectionTestUtils;

import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;

/** The sign-in hook and the failure redirect, without a real provider or database. */
class SignInOidcUserServiceTest {

    static final String ISSUER = "http://localhost:8081/realms/timesheet";
    static final String ALICE_SUB = "11111111-1111-4111-8111-111111111111";

    final SignInPolicy policy = new SignInPolicy(
            new AuthProperties("keycloak", List.of(ISSUER), List.of("firm.test"), false, List.of(), null, List.of()));

    final List<SignInIdentity> provisioned = new ArrayList<>();

    @Test
    void companyUserGetsASessionCarryingOurUserIdAndRole() {
        var service = service(identity -> user(42L, identity, Role.MEMBER));

        var signedIn = service.loadUser(request("alice@firm.test", true));

        assertThat(signedIn).isInstanceOfSatisfying(AppUser.class, appUser -> {
            assertThat(appUser.getUserId()).isEqualTo(42L);
            assertThat(appUser.isAdmin()).isFalse();
            assertThat(appUser.getName()).as("principal name is the provider's subject").isEqualTo(ALICE_SUB);
            assertThat(appUser.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                    .containsExactly(AppUser.ROLE_MEMBER);
        });
        assertThat(provisioned).singleElement().isEqualTo(
                new SignInIdentity(ISSUER, ALICE_SUB, "alice@firm.test", "Alice Martin"));
    }

    @Test
    void adminsAreAlsoMembers() {
        var service = service(identity -> user(7L, identity, Role.ADMIN));

        var signedIn = (AppUser) service.loadUser(request("alice@firm.test", true));

        assertThat(signedIn.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder(AppUser.ROLE_MEMBER, AppUser.ROLE_ADMIN);
    }

    @Test
    void outsiderIsRefusedBeforeAnyAccountIsTouched() {
        var service = service(identity -> user(1L, identity, Role.MEMBER));

        assertThatThrownBy(() -> service.loadUser(request("eve@outside.test", true)))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo("domain_not_allowed"));
        assertThat(provisioned).isEmpty();
    }

    @Test
    void unverifiedEmailIsRefused() {
        var service = service(identity -> user(1L, identity, Role.MEMBER));

        assertThatThrownBy(() -> service.loadUser(request("alice@firm.test", false)))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo("email_not_verified"));
    }

    @Test
    void anAccountRefusalBecomesASignInRefusal() {
        var service = service(identity -> {
            throw new SignInRefusedException(SignInRefusal.ACCOUNT_DISABLED);
        });

        assertThatThrownBy(() -> service.loadUser(request("alice@firm.test", true)))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo("account_disabled"));
    }

    @Test
    void failureRedirectCarriesOurCode() throws Exception {
        var response = new MockHttpServletResponse();
        new SignInFailureHandler().onAuthenticationFailure(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationException(new OAuth2Error("account_conflict")));
        assertThat(response.getRedirectedUrl()).isEqualTo("/?signin_error=account_conflict");
    }

    @Test
    void failureRedirectHidesProviderErrors() throws Exception {
        var response = new MockHttpServletResponse();
        new SignInFailureHandler().onAuthenticationFailure(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationException(new OAuth2Error("invalid_token_response", "<provider text>", null)));
        assertThat(response.getRedirectedUrl()).isEqualTo("/?signin_error=sign_in_failed");

        var other = new MockHttpServletResponse();
        new SignInFailureHandler().onAuthenticationFailure(new MockHttpServletRequest(), other,
                new BadCredentialsException("nope"));
        assertThat(other.getRedirectedUrl()).isEqualTo("/?signin_error=sign_in_failed");
    }

    // ---- helpers ----

    /** The real hook, with Spring's user loading replaced by "build the user from the ID token". */
    private SignInOidcUserService service(Function<SignInIdentity, User> provisioning) {
        return new SignInOidcUserService(
                request -> new DefaultOidcUser(List.of(), request.getIdToken(), "sub"),
                policy,
                identity -> {
                    provisioned.add(identity);
                    return provisioning.apply(identity);
                });
    }

    private static User user(long id, SignInIdentity identity, Role role) {
        User user = new User(identity.email(), identity.name(), identity.issuer(), identity.subject());
        user.changeRole(role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static OidcUserRequest request(String email, boolean verified) {
        ClientRegistration registration = ClientRegistration.withRegistrationId("keycloak")
                .clientId("timesheet-app")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri(ISSUER + "/protocol/openid-connect/auth")
                .tokenUri(ISSUER + "/protocol/openid-connect/token")
                .userNameAttributeName("sub")
                .build();
        Instant now = Instant.now();
        var accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access", now, now.plusSeconds(300));
        var idToken = OidcIdToken.withTokenValue("id-token")
                .issuer(ISSUER)
                .subject(ALICE_SUB)
                .claim("email", email)
                .claim("email_verified", verified)
                .claim("name", "Alice Martin")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();
        return new OidcUserRequest(registration, accessToken, idToken);
    }
}
