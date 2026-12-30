package com.catalog_service.demo.catalog.admin;

import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;

/** A created product, by business ID only: the numeric id is internal. */
public record ProductResponse(String productId, String name, CatalogProductType productType,
        List<AttributeEntry> attributes) {
}
