package com.catalog_service.demo.catalog.model;

/** Lifecycle of a release (docs/catalog-redesign.md, section 6). Matches chk_release_status. */
public enum ReleaseStatus {
    DRAFT,
    IN_TESTING,
    COMPLETED,
    ROLLED_OUT,
    CANCELLED
}
