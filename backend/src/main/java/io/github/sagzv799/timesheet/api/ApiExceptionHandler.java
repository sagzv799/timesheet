package io.github.sagzv799.timesheet.api;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import io.github.sagzv799.timesheet.rules.InvalidDurationException;

/**
 * Every API error, as an RFC 9457 problem document ({@code application/problem+json}):
 *
 * <pre>{"status": 409, "code": "week_submitted", "detail": "This week has been submitted...", "instance": "/api/..."}</pre>
 *
 * <ul>
 *   <li>{@code code} is stable and for the frontend; {@code detail} is for a person.</li>
 *   <li>Validation errors add {@code errors: [{field, message}]}.</li>
 *   <li>Nothing internal reaches the browser: database errors and unexpected exceptions get a generic
 *       detail, and the real cause is logged here instead.</li>
 * </ul>
 * The security layer's 401 and 403 have the same shape ({@code config.ProblemResponses}).
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static final Map<Integer, String> CODES_BY_STATUS = Map.of(
            400, "bad_request",
            401, "signed_out",
            403, "forbidden",
            404, "not_found",
            405, "method_not_allowed",
            406, "not_acceptable",
            409, "conflict",
            415, "unsupported_media_type",
            500, "internal");

    public record FieldProblem(String field, String message) {
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> api(ApiException e, WebRequest request) {
        ProblemDetail problem = problem(e.status(), e.code(), e.getMessage(), request);
        e.properties().forEach(problem::setProperty);
        return ResponseEntity.status(e.status()).body(problem);
    }

    @ExceptionHandler(InvalidDurationException.class)
    ResponseEntity<ProblemDetail> invalidDuration(InvalidDurationException e, WebRequest request) {
        return respond(HttpStatus.BAD_REQUEST, "invalid_duration", e.getMessage(), request);
    }

    /** Two people edited the same thing; the second save loses rather than silently overwriting. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> stale(ObjectOptimisticLockingFailureException e, WebRequest request) {
        return respond(HttpStatus.CONFLICT, "stale",
                "Someone else changed this since you loaded it. Reload and try again.", request);
    }

    /** A database rule caught something the code didn't. Say so without naming tables or constraints. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> integrity(DataIntegrityViolationException e, WebRequest request) {
        log.warn("Database rejected a change on {}: {}", path(request), e.getMostSpecificCause().getMessage());
        return respond(HttpStatus.CONFLICT, "conflict", "That change conflicts with existing data.", request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, WebRequest request) {
        log.error("Unhandled error on {}", path(request), e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "internal",
                "Something went wrong on our side. Please try again.", request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = e.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldProblem::field).thenComparing(FieldProblem::message))
                .toList();
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation", "Some fields need fixing.", request);
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "malformed_request",
                "The request body couldn't be read. Check it's valid JSON of the right shape.", request));
    }

    /** Everything else Spring MVC raises (404, 405, 415, ...): add our code and the path. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
                problem.setProperty("code", CODES_BY_STATUS.getOrDefault(status.value(), "error"));
            }
            if (problem.getInstance() == null) {
                problem.setInstance(URI.create(path(request)));
            }
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private ResponseEntity<ProblemDetail> respond(HttpStatus status, String code, String detail, WebRequest request) {
        return ResponseEntity.status(status).body(problem(status, code, detail, request));
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setInstance(URI.create(path(request)));
        return problem;
    }

    private static String path(WebRequest request) {
        return request instanceof ServletWebRequest servlet ? servlet.getRequest().getRequestURI() : "";
    }
}
