package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Key of {@link BundleProduct}. */
@Embeddable
public record BundleProductId(
        @Column(name = "package_id", length = 64) String packageId,
        @Column(name = "bundle_id", length = 64) String bundleId,
        @Column(name = "product_id", length = 64) String productId) {
}
