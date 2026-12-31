package com.catalog_service.demo.catalog.admin;

import java.util.List;

/**
 * The body of every error response of the catalog admin API: {@code error} names the category
 * (one per status code), {@code message} summarises it, and {@code violations} lists every reason,
 * never empty.
 */
public record ApiError(String error, String message, List<Violation> violations) {
}
