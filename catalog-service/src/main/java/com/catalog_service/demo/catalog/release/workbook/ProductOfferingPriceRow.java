package com.catalog_service.demo.catalog.release.workbook;

/** A {@code Product Offering Price} row; {@code row} is its 1-based Excel row number. */
public record ProductOfferingPriceRow(int row, String productId, String chargeId) {
}
