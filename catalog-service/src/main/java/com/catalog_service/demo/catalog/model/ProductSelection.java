package com.catalog_service.demo.catalog.model;

/**
 * How a product is offered in its bundle (docs/catalog-redesign.md, section 5). Matches
 * chk_bundle_product_selection.
 */
public enum ProductSelection {
    /** Offered, not pre-selected. */
    OPTIONAL,
    /** Pre-selected; the customer may remove it. */
    DEFAULT,
    /** Pre-selected and cannot be removed; an order taking the bundle without it fails. */
    MANDATORY;

    /** Whether the product is in the order before the customer changes anything. */
    public boolean preselected() {
        return this != OPTIONAL;
    }
}
