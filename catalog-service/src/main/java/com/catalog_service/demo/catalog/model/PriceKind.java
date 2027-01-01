package com.catalog_service.demo.catalog.model;

/**
 * The kind of a price version. Matches chk_product_price_kind (docs/catalog-redesign.md, section
 * 9). REGULAR versions follow one another: a new one closes the open-ended one before it. A SALE
 * always has an end and is laid over the regular price without changing it, so the regular price
 * is in effect again when the sale ends. Per charge of a product there is at most one of each kind
 * at any instant, and a SALE covering an instant takes precedence over the REGULAR one.
 */
public enum PriceKind {
    REGULAR,
    SALE
}
