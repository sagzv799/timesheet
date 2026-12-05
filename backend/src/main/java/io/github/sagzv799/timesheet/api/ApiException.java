package io.github.sagzv799.timesheet.api;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * An error the API reports on purpose, turned into a problem document by {@link ApiExceptionHandler}.
 * {@code code} is stable, for the frontend to branch on; {@code detail} is written for a person to read.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient Map<String, Object> properties;

    public ApiException(HttpStatus status, String code, String detail) {
        this(status, code, detail, Map.of());
    }

    public ApiException(HttpStatus status, String code, String detail, Map<String, Object> properties) {
        super(detail);
        this.status = status;
        this.code = code;
        this.properties = Map.copyOf(properties);
    }

    /** Doesn't exist, or isn't yours to see: the API doesn't say which. */
    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "not_found", what + " not found.");
    }

    public static ApiException badRequest(String code, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, detail);
    }

    /** The request is fine, but the current state doesn't allow it (a submitted week, a locked period...). */
    public static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, code, detail);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
