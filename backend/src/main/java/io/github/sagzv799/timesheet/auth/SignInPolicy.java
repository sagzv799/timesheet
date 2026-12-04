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
 *   <li>Then one of two ways in:
 *     <ul>
 *       <li><b>Company domain.</b> The email's domain is one of the company's (exact match: no
 *           subdomains, no look-alikes). With Google ({@code requireHostedDomain}) the {@code hd} claim
 *           must also name a company domain: anyone can create a personal Google account with a
 *           company address as its email, and Google will mark it verified; only {@code hd} proves
 *           the company's Workspace manages the account.</li>
 *       <li><b>Invite list.</b> The exact email is on {@code allowed-emails}. For a deployment with no
 *           Workspace domain (this demo's AWS setup), where personal Google accounts are expected.</li>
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
    private final Set<String> invited;

    public SignInPolicy(AuthProperties properties) {
        this.allowedIssuers = Set.copyOf(properties.allowedIssuers());
        this.allowedDomains = properties.allowedEmailDomains().stream()
                .map(d -> d.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.requireHostedDomain = properties.requireHostedDomain();
        this.invited = properties.allowedEmails().stream()
                .map(e -> e.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        if (allowedIssuers.isEmpty()) {
            throw new IllegalStateException("app.auth.allowed-issuers must be set");
        }
        if (allowedDomains.isEmpty() && invited.isEmpty()) {
            throw new IllegalStateException(
                    "Nobody could sign in: set app.auth.allowed-email-domains or app.auth.allowed-emails");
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
        String email = claims.email().strip().toLowerCase(Locale.ROOT);
        if (allowedDomains.contains(domainOf(email))) {
            if (requireHostedDomain
                    && (claims.hostedDomain() == null
                            || !allowedDomains.contains(claims.hostedDomain().strip().toLowerCase(Locale.ROOT)))) {
                return invited.contains(email) ? Optional.empty() : Optional.of(SignInRefusal.NOT_A_COMPANY_ACCOUNT);
            }
            return Optional.empty();
        }
        if (invited.contains(email)) {
            return Optional.empty();
        }
        return Optional.of(allowedDomains.isEmpty() ? SignInRefusal.NOT_INVITED : SignInRefusal.DOMAIN_NOT_ALLOWED);
    }



    private static String domainOf(String email) {
        int at = email.lastIndexOf('@');
        return at < 0 ? "" : email.substring(at + 1).strip().toLowerCase(Locale.ROOT);
    }
}
