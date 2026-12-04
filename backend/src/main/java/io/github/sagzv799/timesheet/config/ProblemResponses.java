package io.github.sagzv799.timesheet.config;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

/**
 * 401 and 403 from the security layer, as {@code application/problem+json} (RFC 9457), the same
 * shape every API error will have. {@code code} is for the frontend to branch on; {@code detail} is
 * fit to show a person.
 *
 * <ul>
 *   <li>{@code signed_out} (401): send them to {@code /login}.</li>
 *   <li>{@code csrf} (403): the page's token is missing or stale (e.g. their session expired and a new
 *       one started). Reloading fixes it.</li>
 *   <li>{@code forbidden} (403): signed in, but not allowed (a member calling an admin endpoint).</li>
 * </ul>
 */
final class ProblemResponses implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper json;

    ProblemResponses(JsonMapper json) {
        this.json = json;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        write(request, response, HttpStatus.UNAUTHORIZED, "signed_out", "Please sign in to continue.");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException {
        if (e instanceof CsrfException) {
            write(request, response, HttpStatus.FORBIDDEN, "csrf",
                    "Your page is out of date. Reload it and try again.");
        } else {
            write(request, response, HttpStatus.FORBIDDEN, "forbidden", "You don't have permission to do that.");
        }
    }

    private void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code,
            String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setInstance(java.net.URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), problem);
    }
}
