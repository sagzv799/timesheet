package io.github.sagzv799.timesheet.auth;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides whether the person the sign-in provider vouched for may use the app. Plain Java, no Spring.
 *
 * <p>Checks, in order:
 * <ol>
 *   <li>The token came from an issuer we trust (exact match).</li>
 *   <li>It carries an email, and the provider says that email is verified.</li>
 *   <li>Then, depending on what kind of provider it is:
 *     <ul>
 *       <li><b>Closed directory</b> ({@code closedDirectory}, our Cognito user pool in AWS): the provider
 *           only knows people an admin added, so being vouched for is enough.</li>
 *       <li><b>Open provider</b> (anyone can have an account: Google, a shared Keycloak): the email's
 *           domain must be one of the company's (exact match: no subdomains, no look-alikes). With
 *           Google Workspace ({@code requireHostedDomain}) the {@code hd} claim must also name a company
 *           domain: anyone can create a personal Google account with a company address as its email,
 *           and Google will mark it verified; only {@code hd} proves the company's Workspace manages it.</li>
 *     </ul>
 *   </li>
 * </ol>
 */
public final class SignInPolicy {

    /** The claims the decision needs, pulled out of the provider's token. */
    public record Claims(String issuer, String email, Boolean emailVerified, String hostedDomain) {
    }

    private final Set<String> allowedIssuers;
    private final Set<String> allowedDomains;
    private final boolean requireHostedDomain;
    private final boolean closedDirectory;

    public SignInPolicy(AuthProperties properties) {
        this.allowedIssuers = Set.copyOf(properties.allowedIssuers());
        this.allowedDomains = properties.allowedEmailDomains().stream()
                .map(d -> d.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.requireHostedDomain = properties.requireHostedDomain();
        this.closedDirectory = properties.closedDirectory();
        if (allowedIssuers.isEmpty()) {
            throw new IllegalStateException("app.auth.allowed-issuers must be set");
        }
        if (allowedDomains.isEmpty() && !closedDirectory) {
            throw new IllegalStateException(
                    "Nobody could sign in: set app.auth.allowed-email-domains, or app.auth.closed-directory "
                            + "if the issuer only knows people an admin added");
        }
    }

    /** Empty if the person may sign in, otherwise the reason they may not. */
    public Optional<SignInRefusal> check(Claims claims) {
        if (claims.issuer() == null || !allowedIssuers.contains(claims.issuer())) {
            return Optional.of(SignInRefusal.ISSUER_NOT_ALLOWED);
        }
        if (claims.email() == null || claims.email().isBlank()) {
            return Optional.of(SignInRefusal.EMAIL_MISSING);
        }
        if (!Boolean.TRUE.equals(claims.emailVerified())) {
            return Optional.of(SignInRefusal.EMAIL_NOT_VERIFIED);
        }
        if (closedDirectory) {
            return Optional.empty();
        }
        if (!allowedDomains.contains(domainOf(claims.email()))) {
            return Optional.of(SignInRefusal.DOMAIN_NOT_ALLOWED);
        }
        if (requireHostedDomain
                && (claims.hostedDomain() == null
                        || !allowedDomains.contains(claims.hostedDomain().strip().toLowerCase(Locale.ROOT)))) {
            return Optional.of(SignInRefusal.NOT_A_COMPANY_ACCOUNT);
        }
        return Optional.empty();
    }

    private static String domainOf(String email) {
        int at = email.lastIndexOf('@');
        return at < 0 ? "" : email.substring(at + 1).strip().toLowerCase(Locale.ROOT);
    }
}
