package com.catalog_service.demo.catalog.release.workbook;

import com.catalog_service.demo.catalog.model.SubscriptionType;

/**
 * An {@code Offering} row; {@code row} is its 1-based Excel row number. Its {@code type} and
 * {@code subtype} are checked, not kept.
 */
public record OfferingRow(int row, String packageId, String name, Integer version, Boolean inSales,
        SubscriptionType subscriptionType) {
}
