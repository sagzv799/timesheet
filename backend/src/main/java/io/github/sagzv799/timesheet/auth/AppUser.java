package io.github.sagzv799.timesheet.auth;

import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import io.github.sagzv799.timesheet.user.Role;
import io.github.sagzv799.timesheet.user.User;

/**
 * The signed-in person, as stored in their session: the provider's identity plus our own user id and
 * role, so API code never has to look the user up again.
 *
 * <p>The role is fixed for the life of the session, so changing someone's role or deactivating them
 * also ends their sessions (PeopleService): the change takes effect at their next request.
 */
public class AppUser extends DefaultOidcUser {

    /**
     * Sessions are stored serialized in Postgres and outlive deploys. Keep changes to this class
     * compatible (adding a field is; renaming or removing one isn't) and leave this number alone,
     * or every open session fails to load after the next deploy.
     */
    private static final long serialVersionUID = 1L;

    public static final String ROLE_MEMBER = "ROLE_MEMBER";
    public static final String ROLE_ADMIN = "ROLE_ADMIN";

    private final long userId;
    private final Role role;
    private final String displayName;
    private final String email;

    public AppUser(OidcUser signedIn, User user) {
        super(authorities(user.getRole()), signedIn.getIdToken(), signedIn.getUserInfo(), "sub");
        this.userId = user.getId();
        this.role = user.getRole();
        this.displayName = user.getName();
        this.email = user.getEmail();
    }

    /** Everyone is a member; admins are members too. */
    private static List<GrantedAuthority> authorities(Role role) {
        return role == Role.ADMIN
                ? List.of(new SimpleGrantedAuthority(ROLE_MEMBER), new SimpleGrantedAuthority(ROLE_ADMIN))
                : List.of(new SimpleGrantedAuthority(ROLE_MEMBER));
    }

    public long getUserId() {
        return userId;
    }

    public Role getRole() {
        return role;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** Our stored email (lower-cased), which can differ in case from what the provider sent. */
    @Override
    public String getEmail() {
        return email != null ? email : super.getEmail(); // null in sessions from before this field existed
    }
}
