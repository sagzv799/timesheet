package io.github.sagzv799.timesheet.auth;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Turns an accepted sign-in into a row in {@code users}: creates it the first time, refreshes it after.
 *
 * <ul>
 *   <li><b>Matched by issuer + subject, never by email alone.</b> If the email already belongs to a
 *       different identity the sign-in is refused ({@link SignInRefusal#ACCOUNT_CONFLICT}) and an admin
 *       sorts it out. Linking by email would let whoever controls that address at another provider take
 *       over the account.</li>
 *   <li><b>Admins from config, promote only.</b> An email on {@code app.auth.admin-emails} becomes admin
 *       on sign-in; taking it off the list doesn't demote anyone.</li>
 *   <li><b>Deactivated users are refused.</b></li>
 *   <li><b>Every change is audited</b>, with no actor: the system made it.</li>
 * </ul>
 */
@Service
public class UserProvisioning {

    private final UserRepository users;
    private final AuditLog audit;
    private final Set<String> adminEmails;

    public UserProvisioning(UserRepository users, AuditLog audit, AuthProperties auth) {
        this.users = users;
        this.audit = audit;
        this.adminEmails = auth.adminEmails().stream().map(UserProvisioning::normalise)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The user's account after this sign-in. @throws SignInRefusedException if they may not sign in */
    @Transactional
    public User provision(SignInIdentity identity) {
        String email = normalise(identity.email());
        String name = displayName(identity.name(), email);

        return users.findByOidcIssuerAndOidcSubject(identity.issuer(), identity.subject())
                .map(existing -> refresh(existing, email, name))
                .orElseGet(() -> create(identity, email, name));
    }

    private User create(SignInIdentity identity, String email, String name) {
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new SignInRefusedException(SignInRefusal.ACCOUNT_CONFLICT);
        }
        User user = new User(email, name, identity.issuer(), identity.subject());
        if (adminEmails.contains(email)) {
            user.changeRole(Role.ADMIN);
        }
        users.saveAndFlush(user);
        audit.created(null, AuditSubject.USER, user.getId(), user.snapshot());
        return user;
    }

    private User refresh(User user, String email, String name) {
        if (!user.isActive()) {
            throw new SignInRefusedException(SignInRefusal.ACCOUNT_DISABLED);
        }
        if (!email.equalsIgnoreCase(user.getEmail()) && users.findByEmailIgnoreCase(email)
                .filter(other -> !Objects.equals(other.getId(), user.getId())).isPresent()) {
            // Their new address is someone else's account here. Don't move it; an admin has to look.
            throw new SignInRefusedException(SignInRefusal.ACCOUNT_CONFLICT);
        }
        User.Snapshot before = user.snapshot();
        user.updateProfile(email, name);
        if (adminEmails.contains(email) && !user.isAdmin()) {
            user.changeRole(Role.ADMIN);
        }
        User.Snapshot after = user.snapshot();
        if (!after.equals(before)) {
            users.flush();
            audit.updated(null, AuditSubject.USER, user.getId(), before, after);
        }
        return user;
    }

    private static String normalise(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String displayName(String name, String email) {
        return name == null || name.isBlank() ? email : name.strip();
    }
}
