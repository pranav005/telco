package com.catalog_service.demo.catalog.release.definition;

import com.catalog_service.demo.catalog.model.ProductSelection;

/**
 * A product placed in a bundle: one future {@code bundle_product} row. {@code source} is as in
 * {@link PackageDefinition}.
 */
public record ProductNode(String productId, ProductSelection selection, int displayOrder, String source) {
}
