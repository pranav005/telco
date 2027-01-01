package com.catalog_service.demo.catalog.release.definition;

import com.catalog_service.demo.catalog.model.BundleType;

/** A bundle used by the release: one {@code bundle} row, the same in every package that places it. */
public record BundleDefinition(String bundleId, String name, BundleType type) {
}
