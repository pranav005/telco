package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ProductSelection;

/**
 * A {@code Product Offering} row; {@code row} is its 1-based Excel row number. {@code productType}
 * is the row's {@code subtype}, and an empty {@code selection} reads as OPTIONAL.
 */
public record ProductOfferingRow(int row, String bundleId, String productId, CatalogProductType productType,
        String name, ProductSelection selection, Integer sortOrder) {
}
