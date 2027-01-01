package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.CatalogProductType;

/** A {@code products} row; {@code row} is its 1-based Excel row number. */
public record ProductRow(int row, String productId, String name, CatalogProductType productType) {
}
