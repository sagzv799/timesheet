package io.github.sagzv799.timesheet.auth;

/** The person may not sign in, for the given reason. Turned into a redirect with the reason's code. */
public class SignInRefusedException extends RuntimeException {

    private final SignInRefusal refusal;

    public SignInRefusedException(SignInRefusal refusal) {
        super(refusal.name());
        this.refusal = refusal;
    }

    public SignInRefusal refusal() {
        return refusal;
    }
}
