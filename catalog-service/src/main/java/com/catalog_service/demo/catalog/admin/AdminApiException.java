package com.catalog_service.demo.catalog.admin;

import java.util.List;

import org.springframework.http.HttpStatus;

/** A rejected admin request; {@link AdminExceptionHandler} renders it as an {@link ApiError}. */
public class AdminApiException extends RuntimeException {

    static final String BAD_REQUEST = "BAD_REQUEST";
    static final String NOT_FOUND = "NOT_FOUND";
    static final String CONFLICT = "CONFLICT";
    static final String UNPROCESSABLE = "UNPROCESSABLE";

    private final HttpStatus status;
    private final String error;
    private final List<Violation> violations;

    private AdminApiException(HttpStatus status, String error, String message, List<Violation> violations) {
        super(message);
        this.status = status;
        this.error = error;
        this.violations = List.copyOf(violations);
    }

    /**
     * 400: a request that does not fit the API's contract, found by a check the request body's
     * field annotations cannot express; every violation is listed.
     */
    public static AdminApiException badRequest(List<Violation> violations) {
        return new AdminApiException(HttpStatus.BAD_REQUEST, BAD_REQUEST, "The request is malformed", violations);
    }

    /** 404: the request names something that does not exist. */
    public static AdminApiException notFound(String message, Violation violation) {
        return new AdminApiException(HttpStatus.NOT_FOUND, NOT_FOUND, message, List.of(violation));
    }

    /** 409: the request conflicts with stored data. */
    public static AdminApiException conflict(String message, Violation violation) {
        return new AdminApiException(HttpStatus.CONFLICT, CONFLICT, message, List.of(violation));
    }

    /** 409: the request conflicts with stored data in one or more ways, all of them listed. */
    public static AdminApiException conflict(String message, List<Violation> violations) {
        return new AdminApiException(HttpStatus.CONFLICT, CONFLICT, message, violations);
    }

    /** 422: a well-formed request that breaks one or more business rules, all of them listed. */
    public static AdminApiException unprocessable(String message, List<Violation> violations) {
        return new AdminApiException(HttpStatus.UNPROCESSABLE_CONTENT, UNPROCESSABLE, message, violations);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public ApiError toApiError() {
        return new ApiError(error, getMessage(), violations);
    }
}
