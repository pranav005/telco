package com.catalog_service.demo.catalog.model;

/**
 * What kind of subscription a package version is. Matches chk_package_subscription_type. Customers
 * see it; no rule depends on it (docs/catalog-redesign.md, section 1).
 */
public enum SubscriptionType {
    MOBILE_VOICE,
    MOBILE_DATA,
    DEVICE
}
