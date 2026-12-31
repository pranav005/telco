package com.catalog_service.demo.catalog.model;

/** How an upload reached the catalog (docs/catalog-redesign.md, section 15). Matches chk_import_run_channel. */
public enum ImportChannel {
    JSON,
    EXCEL
}
