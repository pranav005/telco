package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.BundleType;

/**
 * A {@code bundles} row; {@code row} is its 1-based Excel row number. {@code parentBundleId} is null
 * for a top-level bundle and {@code maxSelect} is null for no upper limit.
 */
public record BundleRow(int row, String packageId, String bundleId, String parentBundleId, String name,
        BundleType bundleType, Boolean required, Integer minSelect, Integer maxSelect, Integer position) {
}
