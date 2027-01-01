package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;

import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.UsageUnit;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/products/{productId}/prices}: a new version of the product's charge
 * {@code chargeId}, with the charge's terms. Field formats are checked here (400); rules across
 * fields or against stored data are checked by {@link AdminProductService} (422, 409).
 * {@code validFrom} is optional: when it is omitted the version starts now.
 */
public record AddPriceRequest(
        @NotBlank @Size(max = 64) String chargeId,
        @NotNull ChargeType chargeType,
        ChargePeriod period,
        @Positive Integer periodLength,
        @Positive Integer paymentCount,
        UsageUnit usageUnit,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be a three-letter upper-case ISO 4217 code")
        String currency,
        @WholeMicroseconds Instant validFrom,
        @WholeMicroseconds Instant validTo) {
}
