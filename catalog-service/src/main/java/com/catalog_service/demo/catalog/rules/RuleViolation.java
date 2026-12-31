package com.catalog_service.demo.catalog.rules;

/**
 * One publish rule (S1-S10) a package breaks. {@code rule} is the rule ID; {@code bundleId} and
 * {@code productId} name what it concerns, null when the rule is about the whole package.
 */
public record RuleViolation(String rule, String bundleId, String productId, String message) {
}
