package com.catalog_service.demo.catalog.release.definition;

import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;

/**
 * A product used by the release: one {@code product} row with its attributes, in their given order,
 * the same in every package that places it.
 */
public record ProductDefinition(String productId, String name, CatalogProductType type, List<Attribute> attributes) {

    public ProductDefinition {
        attributes = List.copyOf(attributes);
    }

    /** One {@code product_attribute} row. */
    public record Attribute(String name, String value) {
    }
}
