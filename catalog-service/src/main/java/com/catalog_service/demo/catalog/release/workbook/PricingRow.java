package com.catalog_service.demo.catalog.release.workbook;

import java.math.BigDecimal;
import java.time.Instant;

import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.UsageUnit;

/**
 * A {@code Pricing} row, one price version of a charge; {@code row} is its 1-based Excel row number.
 * {@code period}, {@code periodLength}, {@code paymentCount}, {@code usageUnit}, {@code validFrom}
 * and {@code validTo} are null when their cells are empty.
 */
public record PricingRow(int row, String chargeId, ChargeType chargeType, ChargePeriod period, Integer periodLength,
        Integer paymentCount, UsageUnit usageUnit, BigDecimal amount, String currency, Instant validFrom,
        Instant validTo) {
}
