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
 *   <li>The email's domain is one of the company's (exact match: no subdomains, no look-alikes).</li>
 *   <li>Google only ({@code requireHostedDomain}): the {@code hd} claim names a company domain. Anyone can
 *       create a personal Google account with a company address as its email, and Google will mark that
 *       email verified; only {@code hd} proves the account is managed by the company's Workspace.</li>
 * </ol>
 */
public final class SignInPolicy {

    /** The claims the decision needs, pulled out of the provider's token. */
    public record Claims(String issuer, String email, Boolean emailVerified, String hostedDomain) {
    }

    private final Set<String> allowedIssuers;
    private final Set<String> allowedDomains;
    private final boolean requireHostedDomain;

    public SignInPolicy(AuthProperties properties) {
        this.allowedIssuers = Set.copyOf(properties.allowedIssuers());
        this.allowedDomains = properties.allowedEmailDomains().stream()
                .map(d -> d.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.requireHostedDomain = properties.requireHostedDomain();
        if (allowedIssuers.isEmpty() || allowedDomains.isEmpty()) {
            throw new IllegalStateException("app.auth.allowed-issuers and app.auth.allowed-email-domains must be set");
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
