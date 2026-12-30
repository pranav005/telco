package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;

import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductPrice;

/** A created price version. A price has no business ID and its numeric id is never exposed. */
public record PriceVersionResponse(String productId, ChargeType chargeType, BigDecimal amount, String currency,
        Integer installments, Instant validFrom, Instant validTo) {

    static PriceVersionResponse from(ProductPrice price) {
        return new PriceVersionResponse(price.getProductId(), price.getChargeType(), price.getAmount(),
                price.getCurrency(), price.getInstallments(), price.getValidFrom(), price.getValidTo());
    }
}
