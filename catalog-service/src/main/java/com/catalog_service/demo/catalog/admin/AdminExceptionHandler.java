package com.catalog_service.demo.catalog.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Renders every error of the catalog admin API as an {@link ApiError}. 400 is a request that does
 * not fit the API's field contract (unreadable JSON, a missing field, a wrong type or an unknown
 * enum value, a value outside its field's range or format); every field error is listed.
 */
@RestControllerAdvice(basePackageClasses = AdminExceptionHandler.class)
public class AdminExceptionHandler {

    static final String BAD_REQUEST = "BAD_REQUEST";
    public static final String INVALID_FIELD = "INVALID_FIELD";

    @ExceptionHandler(AdminApiException.class)
    public ResponseEntity<ApiError> handleAdminApi(AdminApiException exception) {
        return ResponseEntity.status(exception.getStatus()).body(exception.toApiError());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleInvalidFields(MethodArgumentNotValidException exception) {
        List<Violation> violations = new ArrayList<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            violations.add(new Violation(INVALID_FIELD, error.getField(), error.getDefaultMessage()));
        }
        for (ObjectError error : exception.getBindingResult().getGlobalErrors()) {
            violations.add(new Violation(INVALID_FIELD, null, error.getDefaultMessage()));
        }
        return badRequest(violations);
    }

    /** A query parameter of the wrong type, for example {@code ?dryRun=maybe}. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleParameterType(MethodArgumentTypeMismatchException exception) {
        return badRequest(List.of(new Violation(INVALID_FIELD, exception.getName(), "has the wrong type or format")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException exception) {
        MismatchedInputException mismatch = find(exception, MismatchedInputException.class);
        if (mismatch != null && !mismatch.getPath().isEmpty()) {
            return badRequest(List.of(new Violation(INVALID_FIELD, path(mismatch), describe(mismatch))));
        }
        return badRequest(List.of(new Violation("MALFORMED_JSON", null, "the request body is not valid JSON")));
    }

    private static ResponseEntity<ApiError> badRequest(List<Violation> violations) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError(BAD_REQUEST, "The request is malformed", violations));
    }

    private static String describe(MismatchedInputException mismatch) {
        if (mismatch instanceof InvalidValueException) {
            return mismatch.getOriginalMessage();
        }
        Class<?> target = mismatch.getTargetType();
        if (target != null && target.isEnum()) {
            return "must be one of " + Arrays.toString(target.getEnumConstants());
        }
        if (target == java.time.Instant.class) {
            return "must be an ISO-8601 instant with an offset, for example 2027-01-15T10:00:00Z";
        }
        if (mismatch instanceof InvalidFormatException || target != null) {
            return "has the wrong type or format";
        }
        return "is invalid";
    }

    /** The JSON path of the field, for example {@code attributes[1].name}. */
    private static String path(JacksonException exception) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : exception.getPath()) {
            if (reference.getPropertyName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(reference.getPropertyName());
            } else {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    private static <T extends Throwable> T find(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}
