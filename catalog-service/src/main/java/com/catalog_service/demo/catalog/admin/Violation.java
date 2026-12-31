package com.catalog_service.demo.catalog.admin;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One reason a request was rejected. {@code rule} is a stable code clients can match on,
 * {@code field} the request field it concerns (a JSON path such as {@code attributes[1].name}),
 * omitted when the violation is not about one field.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Violation(String rule, String field, String message) {
}
