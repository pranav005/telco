package com.catalog_service.demo.catalog.model;

/** Lifecycle of a package (docs/catalog-redesign.md, section 6). Matches chk_package_status. */
public enum PackageStatus {
    DRAFT,
    ACTIVE,
    RETIRED
}
