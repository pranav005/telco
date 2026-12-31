package com.catalog_service.demo.catalog.model;

/**
 * What applying a package definition did to its package (docs/catalog-redesign.md, section 15):
 * created it, replaced its name or tree, or found it identical. Matches
 * chk_import_run_package_outcome.
 */
public enum DefinitionOutcome {
    CREATED,
    REPLACED,
    UNCHANGED
}
