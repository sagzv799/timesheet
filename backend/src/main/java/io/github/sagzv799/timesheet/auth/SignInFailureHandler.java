package io.github.sagzv799.timesheet.auth;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A refused or failed sign-in goes back to the app's home page with a short code, e.g.
 * {@code /?signin_error=domain_not_allowed}, for the frontend to explain. Only our own refusal codes
 * pass through; anything else (an expired login attempt, the provider being down) is reported as
 * {@code sign_in_failed}, so provider error text never ends up in the URL.
 */
public class SignInFailureHandler implements AuthenticationFailureHandler {

    static final String GENERIC = "sign_in_failed";

    private static final Set<String> KNOWN = Arrays.stream(SignInRefusal.values())
            .map(SignInRefusal::code)
            .collect(Collectors.toUnmodifiableSet());

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        String code = GENERIC;
        if (exception instanceof OAuth2AuthenticationException oauth && KNOWN.contains(oauth.getError().getErrorCode())) {
            code = oauth.getError().getErrorCode();
        }
        response.sendRedirect(request.getContextPath() + "/?signin_error=" + code);
    }
}
