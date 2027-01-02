package com.catalog_service.demo.catalog.release.definition;

import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;

/**
 * A product used by the release: one {@code product} row with its attributes, in their given order,
 * the same in every package that places it. {@code chargeIds} name its charges, in their given order,
 * from the release's {@code charges}.
 */
public record ProductDefinition(String productId, String name, CatalogProductType type, List<Attribute> attributes,
        List<String> chargeIds) {

    public ProductDefinition {
        attributes = List.copyOf(attributes);
        chargeIds = List.copyOf(chargeIds);
    }

    /** One {@code product_attribute} row. */
    public record Attribute(String name, String value) {
    }
}
