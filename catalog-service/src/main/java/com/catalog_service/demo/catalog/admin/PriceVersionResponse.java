package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;

/**
 * A created price version. A price has no business ID and its numeric id is never exposed.
 * {@code kind} is inferred from the request (a {@code validTo} makes it a SALE). {@code warnings}
 * lists conditions worth a look that did not stop the version being stored, in the same shape as
 * error violations; it is always present and empty when there is nothing to report.
 */
public record PriceVersionResponse(String productId, PriceKind kind, ChargeType chargeType, BigDecimal amount,
        String currency, Integer installments, Instant validFrom, Instant validTo, List<Violation> warnings) {

    public PriceVersionResponse {
        warnings = List.copyOf(warnings);
    }

    static PriceVersionResponse from(ProductPrice price, List<Violation> warnings) {
        return new PriceVersionResponse(price.getProductId(), price.getKind(), price.getChargeType(),
                price.getAmount(), price.getCurrency(), price.getInstallments(), price.getValidFrom(),
                price.getValidTo(), warnings);
    }
}
