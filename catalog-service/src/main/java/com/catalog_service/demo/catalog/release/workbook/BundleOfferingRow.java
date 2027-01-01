package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.BundleType;

/**
 * A {@code Bundle Offering} row; {@code row} is its 1-based Excel row number. {@code parentId} names
 * a package or a bundle, {@code bundleType} is the row's {@code subtype} and {@code maxSelect} is
 * null for no upper limit.
 */
public record BundleOfferingRow(int row, String parentId, String bundleId, BundleType bundleType, String name,
        Integer minSelect, Integer maxSelect, Integer sortOrder) {
}
