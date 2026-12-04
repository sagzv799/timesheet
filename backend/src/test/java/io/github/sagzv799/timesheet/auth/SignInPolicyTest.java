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

    final SignInPolicy keycloak = new SignInPolicy(new AuthProperties("keycloak", List.of(KEYCLOAK), List.of("firm.test"), false, List.of(), null, false));
    final SignInPolicy google = new SignInPolicy(new AuthProperties("google", List.of(GOOGLE), List.of("firm.com"), true, List.of(), null, false));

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

    /** The AWS setup: our own Cognito user pool, where only admins can add people. */
    @Nested
    class ClosedDirectory {

        static final String POOL = "https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123";

        final SignInPolicy cognito = new SignInPolicy(new AuthProperties("cognito",
                List.of(POOL), List.of(), false, List.of(), null, true));

        @Test
        void anyoneThePoolVouchesForIsLetInWhateverTheirDomain() {
            assertThat(cognito.check(new Claims(POOL, "you@gmail.com", true, null))).isEmpty();
            assertThat(cognito.check(new Claims(POOL, "reviewer@example.com", true, null))).isEmpty();
        }

        @Test
        void stillNeedsTheRightIssuerAndAVerifiedEmail() {
            assertThat(cognito.check(new Claims(POOL, "you@gmail.com", false, null)))
                    .contains(SignInRefusal.EMAIL_NOT_VERIFIED);
            assertThat(cognito.check(new Claims("https://cognito-idp.us-east-1.amazonaws.com/us-east-1_SomeoneElse",
                    "you@gmail.com", true, null)))
                    .as("another user pool, even in the same region").contains(SignInRefusal.ISSUER_NOT_ALLOWED);
        }

        @Test
        void anOpenProviderWithNoDomainsLetsNobodyInAndSaysSoAtStartup() {
            assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("google", List.of(GOOGLE), List.of(""), false,
                    List.of(), null, false)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Nobody could sign in");
        }
    }

    @Test
    void misconfigurationFailsAtStartupNotAtSignIn() {
        assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("keycloak", List.of(), List.of("firm.test"), false, List.of(), null, false)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SignInPolicy(new AuthProperties("keycloak", List.of(KEYCLOAK), null, false, List.of(), null, false)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void everyRefusalHasACode() {
        for (SignInRefusal refusal : SignInRefusal.values()) {
            assertThat(refusal.code()).matches("[a-z_]+");
        }
    }
}
