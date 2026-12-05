package io.github.sagzv799.timesheet.admin;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.sagzv799.timesheet.api.ApiException;
import io.github.sagzv799.timesheet.audit.AuditLog;
import io.github.sagzv799.timesheet.audit.AuditSubject;
import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;
import io.github.sagzv799.timesheet.user.UserRepository;

/**
 * Who can use the app, and as what. Accounts are created at first sign-in; here admins change role
 * and deactivate or reactivate. Nobody is ever deleted: their time still has to be billed.
 *
 * <ul>
 *   <li><b>Takes effect now.</b> A session remembers the role it signed in with, so changing someone's
 *       role or deactivating them also ends their open sessions (found in Postgres by their sign-in
 *       identity). Next request, they're signed out; next sign-in, they get the new role or are refused.</li>
 *   <li><b>Not yourself:</b> an admin can't demote or deactivate themselves, so the last admin can't
 *       lock everyone out by accident.</li>
 *   <li>Every change is audited.</li>
 * </ul>
 */
@Service
public class PeopleService {

    public record PersonView(long id, String name, String email, Role role, boolean active, Instant createdAt) {
        static PersonView of(User u) {
            return new PersonView(u.getId(), u.getName(), u.getEmail(), u.getRole(), u.isActive(), u.getCreatedAt());
        }
    }

    private final UserRepository users;
    private final AuditLog audit;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    public PeopleService(UserRepository users, AuditLog audit, FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.users = users;
        this.audit = audit;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public List<PersonView> everyone() {
        return users.findAll().stream()
                .sorted(Comparator.comparing(User::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(User::getId))
                .map(PersonView::of)
                .toList();
    }

    @Transactional
    public PersonView changeRole(long adminId, long userId, Role role) {
        return change(adminId, userId, u -> u.changeRole(role));
    }

    @Transactional
    public PersonView deactivate(long adminId, long userId) {
        return change(adminId, userId, User::deactivate);
    }

    @Transactional
    public PersonView activate(long adminId, long userId) {
        return change(adminId, userId, User::activate);
    }

    private PersonView change(long adminId, long userId, Consumer<User> change) {
        if (adminId == userId) {
            throw ApiException.conflict("cannot_change_yourself",
                    "You can't change your own role or deactivate yourself. Ask another admin.");
        }
        User user = users.lockById(userId).orElseThrow(() -> ApiException.notFound("Person"));
        User.Snapshot before = user.snapshot();
        change.accept(user);
        User.Snapshot after = user.snapshot();
        if (!after.equals(before)) {
            users.flush();
            audit.updated(adminId, AuditSubject.USER, user.getId(), before, after);
            endSessions(user);
        }
        return PersonView.of(user);
    }

    /** Sessions are stored under the sign-in identity's subject (the session's principal name). */
    private void endSessions(User user) {
        sessions.findByPrincipalName(user.getOidcSubject()).keySet().forEach(sessions::deleteById);
    }
}
