package com.catalog_service.demo.catalog.release.workbook;

/** A {@code Product Attributes} row; {@code row} is its 1-based Excel row number. */
public record ProductAttributeRow(int row, String productId, String attributeName, String attributeValue) {
}
