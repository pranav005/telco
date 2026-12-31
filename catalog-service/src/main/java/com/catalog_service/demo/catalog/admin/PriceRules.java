package com.catalog_service.demo.catalog.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;

/**
 * The rules of a new price version (docs/catalog-redesign.md, sections 8 and 9), shared by
 * {@code POST /admin/products/{productId}/prices} and package definitions so both report the same
 * rule codes. Field names are prefixed with {@code fieldPrefix}, so a definition can point at
 * {@code products[1].prices[0].validFrom} where the price API points at {@code validFrom}.
 */
public final class PriceRules {

    public static final String NOT_PAYMENT_PRODUCT = "NOT_PAYMENT_PRODUCT";
    public static final String ONE_TIME_WITH_INSTALLMENTS = "ONE_TIME_WITH_INSTALLMENTS";
    public static final String VALID_FROM_IN_PAST = "VALID_FROM_IN_PAST";
    public static final String VALID_TO_NOT_AFTER_VALID_FROM = "VALID_TO_NOT_AFTER_VALID_FROM";
    public static final String PRICE_OVERLAP = "PRICE_OVERLAP";
    public static final String SALE_OVERLAP = "SALE_OVERLAP";
    public static final String NO_REGULAR_PRICE_AFTER_SALE = "NO_REGULAR_PRICE_AFTER_SALE";

    private PriceRules() {
    }

    /** "Now" in whole microseconds, like timestamptz, so the instant compared is the one stored. */
    public static Instant now(Clock clock) {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** The kind is inferred (section 9): a version with {@code validTo} is a SALE, one without is REGULAR. */
    public static PriceKind kindOf(Instant validTo) {
        return validTo == null ? PriceKind.REGULAR : PriceKind.SALE;
    }

    /** Only PAYMENT products have prices (section 8); {@code field} may be null. */
    public static List<Violation> paymentProductOnly(String productId, CatalogProductType type, String field) {
        if (type == CatalogProductType.PAYMENT) {
            return List.of();
        }
        return List.of(new Violation(NOT_PAYMENT_PRODUCT, field,
                "only PAYMENT products have prices; " + productId + " is " + type));
    }

    /**
     * The checks of product_price that span fields, plus "not in the past" (section 9).
     * {@code validFrom} is the version's effective start.
     */
    public static List<Violation> versionViolations(ChargeType chargeType, Integer installments, Instant validFrom,
            Instant validTo, Instant now, String fieldPrefix) {
        List<Violation> violations = new ArrayList<>();
        if (chargeType == ChargeType.ONE_TIME && installments != null) {
            violations.add(new Violation(ONE_TIME_WITH_INSTALLMENTS, fieldPrefix + "installments",
                    "a ONE_TIME charge has no installments"));
        }
        if (validFrom.isBefore(now)) {
            violations.add(new Violation(VALID_FROM_IN_PAST, fieldPrefix + "validFrom",
                    "validFrom " + validFrom + " is before the current time " + now
                            + "; a price version may not start in the past"));
        }
        if (validTo != null && !validTo.isAfter(validFrom)) {
            violations.add(new Violation(VALID_TO_NOT_AFTER_VALID_FROM, fieldPrefix + "validTo",
                    "validTo must be after validFrom"));
        }
        return violations;
    }

    /** The warning for a sale that ends when no regular price of the product is in effect. */
    public static Violation noRegularPriceAfterSale(String productId, Instant validTo, String field) {
        return new Violation(NO_REGULAR_PRICE_AFTER_SALE, field,
                "no regular price of " + productId + " is in effect at " + validTo
                        + ", when the sale ends; the product has no price from then until a regular"
                        + " price starts");
    }
}
