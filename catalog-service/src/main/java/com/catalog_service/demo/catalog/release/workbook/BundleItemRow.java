package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.ProductSelection;

/** A {@code bundle_items} row; {@code row} is its 1-based Excel row number. */
public record BundleItemRow(int row, String packageId, String bundleId, String productId, Integer position,
        ProductSelection selection) {
}
