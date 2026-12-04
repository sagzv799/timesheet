package io.github.sagzv799.timesheet.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.IntegrationTest;
import io.github.sagzv799.timesheet.audit.AuditAction;
import io.github.sagzv799.timesheet.audit.AuditEntry;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Against the real database. Each test builds its own {@link UserProvisioning} so it can choose the
 * admin list; each runs in a transaction that is rolled back afterwards.
 */
@IntegrationTest
@Transactional
class UserProvisioningTest {

    static final String ISSUER = "http://localhost:8081/realms/timesheet";

    @Autowired UserRepository users;
    @Autowired AuditLog audit;

    @Test
    void firstSignInCreatesAMemberAndAuditsItAsTheSystem() {
        User alice = provisioning().provision(identity("alice-sub", "Alice@Firm.test", "Alice Martin"));

        assertThat(alice.getId()).isNotNull();
        assertThat(alice.getEmail()).as("stored lower-case").isEqualTo("alice@firm.test");
        assertThat(alice.getRole()).isEqualTo(Role.MEMBER);
        assertThat(audit.historyOf(AuditSubject.USER, alice.getId())).singleElement().satisfies(entry -> {
            assertThat(entry.getAction()).isEqualTo(AuditAction.CREATE);
            assertThat(entry.getActorId()).as("no person did this").isNull();
        });
    }

    @Test
    void emailOnTheAdminListBecomesAdminIgnoringCase() {
        User dana = provisioning("DANA@firm.test").provision(identity("dana-sub", "dana@firm.test", "Dana Reyes"));
        assertThat(dana.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void returningUserIsMatchedByIdentityNotEmail() {
        User first = provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice Martin"));

        // Alice got married and her address changed at the provider. Same identity, so same account.
        User again = provisioning().provision(identity("alice-sub", "alice.okafor@firm.test", "Alice Okafor"));

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(again.getEmail()).isEqualTo("alice.okafor@firm.test");
        assertThat(again.getName()).isEqualTo("Alice Okafor");
        assertThat(users.count()).isEqualTo(1);
        assertThat(audit.historyOf(AuditSubject.USER, first.getId())).extracting(AuditEntry::getAction)
                .containsExactly(AuditAction.CREATE, AuditAction.UPDATE);
    }

    @Test
    void signingInAgainWithNothingChangedWritesNoAuditRow() {
        User alice = provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice Martin"));
        provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice Martin"));

        assertThat(audit.historyOf(AuditSubject.USER, alice.getId())).hasSize(1);
    }

    @Test
    void anEmailBelongingToAnotherIdentityIsNeverLinked() {
        provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice Martin"));

        // Someone else turns up with Alice's address under a different identity (re-created at the
        // provider, or a second provider). Linking by email would hand them Alice's timesheets.
        assertThatThrownBy(() -> provisioning().provision(identity("someone-else", "alice@firm.test", "Alice?")))
                .isInstanceOfSatisfying(SignInRefusedException.class,
                        e -> assertThat(e.refusal()).isEqualTo(SignInRefusal.ACCOUNT_CONFLICT));
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void changingYourEmailToSomeoneElsesIsRefused() {
        provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice"));
        provisioning().provision(identity("bob-sub", "bob@firm.test", "Bob"));

        assertThatThrownBy(() -> provisioning().provision(identity("bob-sub", "alice@firm.test", "Bob")))
                .isInstanceOfSatisfying(SignInRefusedException.class,
                        e -> assertThat(e.refusal()).isEqualTo(SignInRefusal.ACCOUNT_CONFLICT));
    }

    @Test
    void deactivatedUserIsRefused() {
        User alice = provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice"));
        alice.deactivate();
        users.flush();

        assertThatThrownBy(() -> provisioning().provision(identity("alice-sub", "alice@firm.test", "Alice")))
                .isInstanceOfSatisfying(SignInRefusedException.class,
                        e -> assertThat(e.refusal()).isEqualTo(SignInRefusal.ACCOUNT_DISABLED));
    }

    @Test
    void addingSomeoneToTheAdminListPromotesThemAtTheirNextSignIn() {
        User bob = provisioning().provision(identity("bob-sub", "bob@firm.test", "Bob"));
        assertThat(bob.getRole()).isEqualTo(Role.MEMBER);

        User promoted = provisioning("bob@firm.test").provision(identity("bob-sub", "bob@firm.test", "Bob"));

        assertThat(promoted.getRole()).isEqualTo(Role.ADMIN);
        assertThat(audit.historyOf(AuditSubject.USER, bob.getId())).last()
                .extracting(AuditEntry::getAction).isEqualTo(AuditAction.UPDATE);
    }

    @Test
    void takingSomeoneOffTheAdminListDoesNotDemoteThem() {
        provisioning("dana@firm.test").provision(identity("dana-sub", "dana@firm.test", "Dana"));

        User dana = provisioning().provision(identity("dana-sub", "dana@firm.test", "Dana"));

        assertThat(dana.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void missingNameFallsBackToTheEmail() {
        User user = provisioning().provision(identity("x-sub", "x@firm.test", "  "));
        assertThat(user.getName()).isEqualTo("x@firm.test");
    }

    // ---- helpers ----

    private UserProvisioning provisioning(String... adminEmails) {
        return new UserProvisioning(users, audit,
                new AuthProperties("keycloak", List.of(ISSUER), List.of("firm.test"), false, List.of(adminEmails), null, List.of()));
    }

    private static SignInIdentity identity(String subject, String email, String name) {
        return new SignInIdentity(ISSUER, subject, email, name);
    }
}
