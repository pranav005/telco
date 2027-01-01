package com.catalog_service.demo.catalog.model;

/**
 * How a charge is billed. Matches chk_product_price_charge_type. A RECURRING charge has a
 * {@link ChargePeriod} and a period length, and optionally a number of payments; a USAGE charge
 * has a {@link UsageUnit}; a ONE_TIME charge has neither (docs/catalog-redesign.md, section 5).
 */
public enum ChargeType {
    ONE_TIME,
    RECURRING,
    USAGE
}
