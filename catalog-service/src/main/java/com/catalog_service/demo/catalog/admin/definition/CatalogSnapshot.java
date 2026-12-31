package com.catalog_service.demo.catalog.admin.definition;

import java.util.List;
import java.util.Map;

import com.catalog_service.demo.catalog.model.BundleProduct;
import com.catalog_service.demo.catalog.model.CatalogBundle;
import com.catalog_service.demo.catalog.model.CatalogPackage;
import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.PackageBundle;
import com.catalog_service.demo.catalog.model.ProductPrice;

/**
 * What the catalog holds of everything a definition names, read once in the applying transaction.
 *
 * @param existingPackage the package as it was before this apply, or null if it did not exist
 * @param storedBundles the existing package's {@code package_bundle} rows
 * @param storedPlacements the existing package's {@code bundle_product} rows
 * @param products existing products the definition names, by business ID
 * @param attributes their attributes, name to value
 * @param prices every stored price version of those products
 * @param bundles existing bundles the definition names, by business ID
 */
record CatalogSnapshot(CatalogPackage existingPackage, List<PackageBundle> storedBundles,
        List<BundleProduct> storedPlacements, Map<String, CatalogProduct> products,
        Map<String, Map<String, String>> attributes, Map<String, List<ProductPrice>> prices,
        Map<String, CatalogBundle> bundles) {

    Map<String, String> attributesOf(String productId) {
        return attributes.getOrDefault(productId, Map.of());
    }

    List<ProductPrice> pricesOf(String productId) {
        return prices.getOrDefault(productId, List.of());
    }
}
