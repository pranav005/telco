package com.catalog_service.demo.catalog.release.definition;

import java.util.List;

import com.catalog_service.demo.catalog.model.SubscriptionType;

/**
 * One package version with its tree; {@code bundles} are its top-level bundles. {@code source} says
 * where the version came from, such as the workbook row {@code Offering!2:2}, and is the
 * {@code field} of its rule violations; it is null for a definition built from stored rows.
 */
public record PackageDefinition(String packageId, int version, String name, boolean inSales,
        SubscriptionType subscriptionType, List<BundleNode> bundles, String source) {

    public PackageDefinition {
        bundles = List.copyOf(bundles);
    }
}
