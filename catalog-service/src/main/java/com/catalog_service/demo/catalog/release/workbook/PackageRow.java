package com.catalog_service.demo.catalog.release.workbook;

/** A {@code packages} row; {@code row} is its 1-based Excel row number. */
public record PackageRow(int row, String packageId, Integer version, String name) {
}
