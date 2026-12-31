package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;

import com.catalog_service.demo.catalog.model.ChargeType;
import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code POST /admin/products/{productId}/prices}. Field formats are checked here (400);
 * rules across fields or against stored data are checked by {@link AdminProductService} (422, 409).
 * {@code validFrom} is optional: when it is omitted the version starts now. A package definition
 * uses the same fields for its price entries (section 15), and its export leaves out null fields.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AddPriceRequest(
        @NotNull ChargeType chargeType,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be a three-letter upper-case ISO 4217 code")
        String currency,
        @Positive Integer installments,
        @WholeMicroseconds Instant validFrom,
        @WholeMicroseconds Instant validTo) {
}
