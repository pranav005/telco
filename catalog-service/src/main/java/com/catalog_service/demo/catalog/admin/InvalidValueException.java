package com.catalog_service.demo.catalog.admin;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * A JSON value a custom deserializer rejects with a message meant for the admin, for example an
 * attribute name given twice. {@link AdminExceptionHandler} reports its message as it is, at the
 * value's JSON path.
 */
public class InvalidValueException extends MismatchedInputException {

    public InvalidValueException(JsonParser parser, String message) {
        super(parser, message);
    }
}
