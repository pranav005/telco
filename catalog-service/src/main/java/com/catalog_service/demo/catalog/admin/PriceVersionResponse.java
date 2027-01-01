package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.model.UsageUnit;

/**
 * A created price version of the charge {@code chargeId}, with the charge's terms. A price has no
 * business ID and its numeric id is never exposed. {@code kind} is inferred from the request (a
 * {@code validTo} makes it a SALE). {@code warnings} lists conditions worth a look that did not
 * stop the version being stored, in the same shape as error violations; it is always present and
 * empty when there is nothing to report.
 */
public record PriceVersionResponse(String productId, String chargeId, PriceKind kind, ChargeType chargeType,
        ChargePeriod period, Integer periodLength, Integer paymentCount, UsageUnit usageUnit, BigDecimal amount,
        String currency, Instant validFrom, Instant validTo, List<Violation> warnings) {

    public PriceVersionResponse {
        warnings = List.copyOf(warnings);
    }

    static PriceVersionResponse from(ProductPrice price, List<Violation> warnings) {
        return new PriceVersionResponse(price.getProductId(), price.getChargeId(), price.getKind(),
                price.getChargeType(), price.getPeriod(), price.getPeriodLength(), price.getPaymentCount(),
                price.getUsageUnit(), price.getAmount(), price.getCurrency(), price.getValidFrom(),
                price.getValidTo(), warnings);
    }
}
