package io.github.sagzv799.timesheet.auth;

import java.util.function.Function;

import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import io.github.sagzv799.timesheet.user.User;

/**
 * Runs during sign-in, right after the provider hands back the person's identity:
 * <ol>
 *   <li>Spring loads the user as usual (the delegate).</li>
 *   <li>{@link SignInPolicy} decides whether this person may use the app at all.</li>
 *   <li>The account is created or refreshed ({@link UserProvisioning}).</li>
 *   <li>The session gets an {@link AppUser} carrying our user id and role.</li>
 * </ol>
 * Any refusal becomes an {@link OAuth2AuthenticationException} with the refusal's code, which the
 * failure handler passes on to the frontend.
 */
public class SignInOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
    private final SignInPolicy policy;
    private final Function<SignInIdentity, User> provisioning;

    public SignInOidcUserService(OAuth2UserService<OidcUserRequest, OidcUser> delegate, SignInPolicy policy,
            Function<SignInIdentity, User> provisioning) {
        this.delegate = delegate;
        this.policy = policy;
        this.provisioning = provisioning;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) throws OAuth2AuthenticationException {
        OidcUser signedIn = delegate.loadUser(request);
        String issuer = signedIn.getIdToken().getIssuer() == null ? null : signedIn.getIdToken().getIssuer().toString();

        policy.check(new SignInPolicy.Claims(issuer, signedIn.getEmail(), signedIn.getEmailVerified(),
                signedIn.getClaimAsString("hd"))).ifPresent(refusal -> {
                    throw refused(refusal);
                });

        try {
            User user = provisioning.apply(
                    new SignInIdentity(issuer, signedIn.getSubject(), signedIn.getEmail(), signedIn.getFullName()));
            return new AppUser(signedIn, user);
        } catch (SignInRefusedException e) {
            throw refused(e.refusal());
        }
    }

    private static OAuth2AuthenticationException refused(SignInRefusal refusal) {
        return new OAuth2AuthenticationException(new OAuth2Error(refusal.code()), refusal.name());
    }
}
