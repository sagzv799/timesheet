package io.github.sagzv799.timesheet.auth;

/**
 * Who the sign-in provider says this is, after {@link SignInPolicy} has accepted them.
 * {@code issuer} + {@code subject} is the identity; email and name are just current details.
 */
public record SignInIdentity(String issuer, String subject, String email, String name) {
}
