package com.catalog_service.demo.catalog.release.workbook;

import java.math.BigDecimal;
import java.time.Instant;

import com.catalog_service.demo.catalog.model.ChargeType;

/**
 * A {@code prices} row; {@code row} is its 1-based Excel row number. {@code installments},
 * {@code validFrom} and {@code validTo} are null when their cells are empty.
 */
public record PriceRow(int row, String productId, ChargeType chargeType, BigDecimal amount, String currency,
        Integer installments, Instant validFrom, Instant validTo) {
}
