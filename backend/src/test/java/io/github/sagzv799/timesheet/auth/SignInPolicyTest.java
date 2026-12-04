package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.sagzv799.timesheet.auth.SignInPolicy.Claims;

class SignInPolicyTest {

    static final String KEYCLOAK = "http://localhost:8081/realms/timesheet";
    static final String GOOGLE = "https://accounts.google.com";

    final SignInPolicy keycloak = new SignInPolicy(new AuthProperties("keycloak", List.of(KEYCLOAK), List.of("firm.test"), false, List.of(), null, List.of()));
    final SignInPolicy google = new SignInPolicy(new AuthProperties("google", List.of(GOOGLE), List.of("firm.com"), true, List.of(), null, List.of()));

    @Test
    void companyEmailFromTheTrustedIssuerIsLetIn() {
        assertThat(keycloak.check(new Claims(KEYCLOAK, "alice@firm.test", true, null))).isEmpty();
    }

    @Test
    void emailDomainIsCaseInsensitive() {
        assertThat(keycloak.check(new Claims(KEYCLOAK, "Alice@FIRM.Test", true, null))).isEmpty();
    }

    @ParameterizedTest(name = "{0} is refused")
    @ValueSource(strings = {
            "eve@outside.test",
            "eve@sub.firm.test",       // subdomain
            "eve@firm.test.evil.com",  // look-alike suffix
            "eve@notfirm.test",        // look-alike prefix
            "firm.test@evil.com",      // the domain in the local part
            "no-at-sign",
    })
    void otherDomainsAreRefused(String email) {
        assertThat(keycloak.check(new Claims(KEYCLOAK, email, true, null))).contains(SignInRefusal.DOMAIN_NOT_ALLOWED);
    }

    @Test
    void untrustedIssuerIsRefusedEvenWithACompanyEmail() {
        assertThat(keycloak.check(new Claims("http://evil.test/realms/timesheet", "alice@firm.test", true, null)))
                .contains(SignInRefusal.ISSUER_NOT_ALLOWED);
        assertThat(keycloak.check(new Claims(KEYCLOAK + "/", "alice@firm.test", true, null)))
                .as("compared exactly, trailing slash included")
                .contains(SignInRefusal.ISSUER_NOT_ALLOWED);
        assertThat(keycloak.check(new Claims(null, "alice@firm.test", true, null)))
                .contains(SignInRefusal.ISSUER_NOT_ALLOWED);
    }

    @Test
    void missingEmailIsRefused() {
        assertThat(keycloak.check(new Claims(KEYCLOAK, null, true, null))).contains(SignInRefusal.EMAIL_MISSING);
        assertThat(keycloak.check(new Claims(KEYCLOAK, " ", true, null))).contains(SignInRefusal.EMAIL_MISSING);
    }

    @Test
    void unverifiedOrUnknownVerificationIsRefused() {
        assertThat(keycloak.check(new Claims(KEYCLOAK, "alice@firm.test", false, null))).contains(SignInRefusal.EMAIL_NOT_VERIFIED);
        assertThat(keycloak.check(new Claims(KEYCLOAK, "alice@firm.test", null, null))).contains(SignInRefusal.EMAIL_NOT_VERIFIED);
    }

    @Nested
    class Google {

        @Test
        void workspaceAccountIsLetIn() {
            assertThat(google.check(new Claims(GOOGLE, "alice@firm.com", true, "firm.com"))).isEmpty();
        }

        @Test
        void personalGoogleAccountUsingACompanyAddressIsRefused() {
            // Verified company email, but no hd claim: a consumer account, not managed by the company.
            assertThat(google.check(new Claims(GOOGLE, "alice@firm.com", true, null)))
                    .contains(SignInRefusal.NOT_A_COMPANY_ACCOUNT);
        }

        @Test
        void accountFromAnotherWorkspaceIsRefused() {
            assertThat(google.check(new Claims(GOOGLE, "alice@firm.com", true, "other.com")))
                    .contains(SignInRefusal.NOT_A_COMPANY_ACCOUNT);
        }
    }

    /** The AWS demo setup: no Workspace domain, personal Google accounts, an explicit invite list. */
    @Nested
    class InviteList {

        final SignInPolicy invites = new SignInPolicy(new AuthProperties("google",
                List.of(GOOGLE), List.of(), false, List.of(), null, List.of("you@gmail.com", " Reviewer@Example.com ")));

        @Test
        void invitedPersonalAccountIsLetIn() {
            assertThat(invites.check(new Claims(GOOGLE, "you@gmail.com", true, null))).isEmpty();
            assertThat(invites.check(new Claims(GOOGLE, "reviewer@example.com", true, null)))
                    .as("list entries are trimmed and compared ignoring case").isEmpty();
        }

        @Test
        void anyoneElseIsToldTheyWerentInvited() {
            assertThat(invites.check(new Claims(GOOGLE, "stranger@gmail.com", true, null)))
                    .contains(SignInRefusal.NOT_INVITED);
        }

        @Test
        void invitedButUnverifiedOrFromTheWrongIssuerIsStillRefused() {
            assertThat(invites.check(new Claims(GOOGLE, "you@gmail.com", false, null)))
                    .contains(SignInRefusal.EMAIL_NOT_VERIFIED);
            assertThat(invites.check(new Claims("https://evil.test", "you@gmail.com", true, null)))
                    .contains(SignInRefusal.ISSUER_NOT_ALLOWED);
        }

        @Test
        void withACompanyDomainTooBothWaysInWork() {
            var both = new SignInPolicy(new AuthProperties("google", List.of(GOOGLE), List.of("firm.com"), true,
                    List.of(), null, List.of("contractor@gmail.com")));

            assertThat(both.check(new Claims(GOOGLE, "alice@firm.com", true, "firm.com"))).isEmpty();
            assertThat(both.check(new Claims(GOOGLE, "contractor@gmail.com", true, null))).isEmpty();
            assertThat(both.check(new Claims(GOOGLE, "alice@firm.com", true, null)))
                    .as("domain path still demands a Workspace account").contains(SignInRefusal.NOT_A_COMPANY_ACCOUNT);
            assertThat(both.check(new Claims(GOOGLE, "stranger@gmail.com", true, null)))
                    .contains(SignInRefusal.DOMAIN_NOT_ALLOWED);
        }

        @Test
        void anEmptyListFromTheEnvironmentLetsNobodyIn() {
            // ALLOWED_EMAILS="" arrives as a list with one blank entry.
            assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("google", List.of(GOOGLE), List.of(), false,
                    List.of(), null, List.of(""))))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Nobody could sign in");
        }
    }

    @Test
    void misconfigurationFailsAtStartupNotAtSignIn() {
        assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("keycloak", List.of(), List.of("firm.test"), false, List.of(), null, List.of())))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("keycloak", List.of(KEYCLOAK), null, false, List.of(), null, List.of())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void everyRefusalHasACode() {
        for (SignInRefusal refusal : SignInRefusal.values()) {
            assertThat(refusal.code()).matches("[a-z_]+");
        }
    }
}
