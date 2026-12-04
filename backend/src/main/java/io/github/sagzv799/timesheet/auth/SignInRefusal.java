package io.github.sagzv799.timesheet.auth;

/**
 * Why a sign-in was refused. The code ends up in the redirect URL ({@code /?signin_error=<code>}) for
 * the frontend to explain.
 */
public enum SignInRefusal {
    // From SignInPolicy: what the provider told us about the person isn't good enough.
    ISSUER_NOT_ALLOWED("issuer_not_allowed"),
    EMAIL_MISSING("email_missing"),
    EMAIL_NOT_VERIFIED("email_not_verified"),
    DOMAIN_NOT_ALLOWED("domain_not_allowed"),
    NOT_A_COMPANY_ACCOUNT("not_a_company_account"),

    // From UserProvisioning: the person is fine, but their account in the app isn't.
    ACCOUNT_DISABLED("account_disabled"),
    /** The email already belongs to a different sign-in identity. Never linked automatically. */
    ACCOUNT_CONFLICT("account_conflict");

    private final String code;

    SignInRefusal(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
