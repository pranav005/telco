package com.catalog_service.demo.catalog.release.definition;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything one release defines: its package versions and the bundles, products and charges they
 * use (docs/catalog-redesign.md, section 15). It holds no workbook or database types, so a release read
 * from a workbook and one read back from stored rows are checked by the same rules.
 *
 * <p>{@code bundles}, {@code products} and {@code charges} are keyed by business ID and keep the order
 * they are given in, because the writer inserts new bundles and products in that order (business-ID
 * order).
 */
public record ReleaseDefinition(List<PackageDefinition> packages, Map<String, BundleDefinition> bundles,
        Map<String, ProductDefinition> products, Map<String, ChargeDefinition> charges) {

    public ReleaseDefinition {
        packages = List.copyOf(packages);
        bundles = Collections.unmodifiableMap(new LinkedHashMap<>(bundles));
        products = Collections.unmodifiableMap(new LinkedHashMap<>(products));
        charges = Collections.unmodifiableMap(new LinkedHashMap<>(charges));
    }
}
