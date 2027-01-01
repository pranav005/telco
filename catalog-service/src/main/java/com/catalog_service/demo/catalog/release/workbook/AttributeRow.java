package com.catalog_service.demo.catalog.release.workbook;

/** An {@code attributes} row; {@code row} is its 1-based Excel row number. */
public record AttributeRow(int row, String productId, String name, String value) {
}
