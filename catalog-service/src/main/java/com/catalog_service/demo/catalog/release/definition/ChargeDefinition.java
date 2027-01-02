package com.catalog_service.demo.catalog.release.definition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.UsageUnit;

/**
 * A charge used by the release, such as an activation fee or a monthly charge: its terms and its
 * price versions, in their given order. Every product that has the charge gets its own copy of
 * these versions as {@code product_price} rows (docs/catalog-redesign.md, sections 5 and 15).
 */
public record ChargeDefinition(String chargeId, ChargeType chargeType, ChargePeriod period, Integer periodLength,
        Integer paymentCount, UsageUnit usageUnit, String currency, List<PriceVersion> versions) {

    public ChargeDefinition {
        versions = List.copyOf(versions);
    }

    /**
     * One price version of the charge. {@code validFrom} is null for a version that starts when it is
     * written, and {@code validTo} null for an open-ended one. {@code source} is as in
     * {@link PackageDefinition}.
     */
    public record PriceVersion(BigDecimal amount, Instant validFrom, Instant validTo, String source) {
    }
}
