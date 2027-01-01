package com.catalog_service.demo.catalog.release.definition;

import java.util.List;

/**
 * A bundle placed in a package version or in another bundle, with the selection rules of that
 * placement: one future {@code package_bundle} row. {@code maxSelect} is null for no upper limit.
 * {@code source} is as in {@link PackageDefinition}.
 */
public record BundleNode(String bundleId, int minSelect, Integer maxSelect, int displayOrder, List<BundleNode> bundles,
        List<ProductNode> products, String source) {

    public BundleNode {
        bundles = List.copyOf(bundles);
        products = List.copyOf(products);
    }
}
