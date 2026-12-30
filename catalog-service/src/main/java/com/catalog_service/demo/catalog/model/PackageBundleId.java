package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Key of {@link PackageBundle}: a bundle appears once per package. */
@Embeddable
public record PackageBundleId(
        @Column(name = "package_id", length = 64) String packageId,
        @Column(name = "bundle_id", length = 64) String bundleId) {
}
