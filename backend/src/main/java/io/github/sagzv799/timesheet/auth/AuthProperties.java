package io.github.sagzv799.timesheet.auth;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may sign in, set per environment ({@code application-local.yml}, {@code application-aws.yml}).
 *
 * @param registrationId       which configured sign-in provider {@code /login} sends people to
 * @param allowedIssuers       token issuers we accept, compared exactly
 * @param allowedEmailDomains  company email domains, e.g. {@code firm.com}; exact match, no subdomains
 * @param requireHostedDomain  Google Workspace only: also require the {@code hd} claim to be one of the
 *                             allowed domains, which proves a company-managed account (see {@link SignInPolicy})
 * @param adminEmails          people who become admins when they sign in. Promotes only: removing an
 *                             email later doesn't demote anyone (admins can also be made in the app)
 * @param endSessionUri        the provider's logout page, as a template, so logging out of the app ends
 *                             the provider's session too. {@code {home}} becomes where to come back to,
 *                             {@code {idToken}} the person's ID token. Optional: without it, logout ends
 *                             our session only
 * @param closedDirectory      the issuer only knows people an admin added (our Cognito user pool, with
 *                             self-sign-up off), so anyone it vouches for with a verified email may sign
 *                             in, whatever their domain
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        String registrationId,
        List<String> allowedIssuers,
        List<String> allowedEmailDomains,
        boolean requireHostedDomain,
        List<String> adminEmails,
        String endSessionUri,
        boolean closedDirectory) {

    public AuthProperties {
        allowedIssuers = cleaned(allowedIssuers);
        allowedEmailDomains = cleaned(allowedEmailDomains);
        adminEmails = cleaned(adminEmails);
    }

    /** Lists set from an environment variable arrive comma-separated and may be empty: drop blanks. */
    private static List<String> cleaned(List<String> values) {
        return values == null ? List.of() : values.stream().map(String::strip).filter(v -> !v.isEmpty()).toList();
    }
}
