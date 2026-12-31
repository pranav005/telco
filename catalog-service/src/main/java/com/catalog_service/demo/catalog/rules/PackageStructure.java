package com.catalog_service.demo.catalog.rules;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductSelection;

/**
 * A package's tree as flat rows, the way it is stored (docs/catalog-redesign.md, section 5): one
 * {@link BundleNode} per {@code package_bundle} row and one {@link ProductNode} per
 * {@code bundle_product} row, plus every price version of the package's products. Flat rows rather
 * than a nested tree, so the rules can also find what a nested tree cannot hold, such as a cycle in
 * {@code parent_bundle_id} (S8) or a display order used twice (S10).
 *
 * @param prices every price version of each product, by product business ID; a product without
 *        versions may be missing
 */
public record PackageStructure(List<BundleNode> bundles, List<ProductNode> products,
        Map<String, List<PriceVersion>> prices) {

    public PackageStructure {
        bundles = List.copyOf(bundles);
        products = List.copyOf(products);
        prices = Map.copyOf(prices);
    }

    /** A bundle placed in the package: its {@code package_bundle} row and its bundle's type. */
    public record BundleNode(String bundleId, BundleType type, String parentBundleId, boolean required,
            int minSelect, Integer maxSelect, int displayOrder) {
    }

    /**
     * A product placed in one bundle of the package: its {@code bundle_product} row (with how the
     * product is offered there) and its product's type.
     */
    public record ProductNode(String bundleId, String productId, CatalogProductType type,
            ProductSelection selection, boolean active, int displayOrder) {
    }

    /** The parts of a stored price version the rules read. {@code validTo} null means open-ended. */
    public record PriceVersion(PriceKind kind, String currency, Instant validFrom, Instant validTo) {

        /** Whether this version is valid at {@code at}: {@code validFrom <= at < validTo} (section 9). */
        public boolean covers(Instant at) {
            return !validFrom.isAfter(at) && (validTo == null || validTo.isAfter(at));
        }
    }
}
