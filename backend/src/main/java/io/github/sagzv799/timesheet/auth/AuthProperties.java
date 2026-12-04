package io.github.sagzv799.timesheet.auth;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may sign in, set per environment ({@code application-local.yml}, {@code application-aws.yml}).
 *
 * @param registrationId       which configured sign-in provider {@code /login} sends people to
 * @param allowedIssuers       token issuers we accept, compared exactly
 * @param allowedEmailDomains  company email domains, e.g. {@code firm.com}; exact match, no subdomains
 * @param requireHostedDomain  Google only: also require the {@code hd} claim to be one of the allowed
 *                             domains, which proves a company-managed account (see {@link SignInPolicy})
 * @param adminEmails          people who become admins when they sign in. Promotes only: removing an
 *                             email later doesn't demote anyone (admins can also be made in the app)
 * @param endSessionUri        the provider's logout page, to end its session too when someone logs out
 *                             of the app. Optional: Google has none, so there logout ends ours only
 * @param allowedEmails        an invite list: these exact addresses may sign in whatever their domain
 *                             (still verified, still from a trusted issuer). How the AWS deployment
 *                             works without a Workspace domain
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        String registrationId,
        List<String> allowedIssuers,
        List<String> allowedEmailDomains,
        boolean requireHostedDomain,
        List<String> adminEmails,
        String endSessionUri,
        List<String> allowedEmails) {

    public AuthProperties {
        allowedIssuers = allowedIssuers == null ? List.of() : List.copyOf(allowedIssuers);
        allowedEmailDomains = cleaned(allowedEmailDomains);
        adminEmails = cleaned(adminEmails);
        allowedEmails = cleaned(allowedEmails);
    }

    /** Lists set from an environment variable arrive comma-separated and may be empty: drop blanks. */
    private static List<String> cleaned(List<String> values) {
        return values == null ? List.of() : values.stream().map(String::strip).filter(v -> !v.isEmpty()).toList();
    }
}
