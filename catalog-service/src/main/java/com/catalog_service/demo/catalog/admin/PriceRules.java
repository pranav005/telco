package com.catalog_service.demo.catalog.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.UsageUnit;

/**
 * The rules of a new price version (docs/catalog-redesign.md, sections 8 and 9), shared by
 * {@code POST /admin/products/{productId}/prices} and package definitions so both report the same
 * rule codes. Field names are prefixed with {@code fieldPrefix}, so a definition can point at
 * {@code products[1].prices[0].validFrom} where the price API points at {@code validFrom}.
 */
public final class PriceRules {

    public static final String NOT_PAYMENT_PRODUCT = "NOT_PAYMENT_PRODUCT";
    public static final String INVALID_CHARGE_TERMS = "INVALID_CHARGE_TERMS";
    public static final String UNKNOWN_CHARGE = "UNKNOWN_CHARGE";
    public static final String CHARGE_TERMS_DIFFER = "CHARGE_TERMS_DIFFER";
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
     * The terms fit the charge type, as the checks of product_price require (section 5): a RECURRING
     * charge has a period and a period length, only a RECURRING charge has a period, a period length
     * or a number of payments, and exactly a USAGE charge has a usage unit. One violation per
     * offending field.
     */
    public static List<Violation> chargeTermsViolations(ChargeType chargeType, ChargePeriod period,
            Integer periodLength, Integer paymentCount, UsageUnit usageUnit, String fieldPrefix) {
        List<Violation> violations = new ArrayList<>();
        if (chargeType == ChargeType.RECURRING) {
            if (period == null) {
                violations.add(invalidTerm(fieldPrefix, "period", "a RECURRING charge needs a period"));
            }
            if (periodLength == null) {
                violations.add(invalidTerm(fieldPrefix, "periodLength", "a RECURRING charge needs a periodLength"));
            }
        } else {
            String onlyRecurring = "only a RECURRING charge has %s; this charge is " + chargeType;
            if (period != null) {
                violations.add(invalidTerm(fieldPrefix, "period", onlyRecurring.formatted("a period")));
            }
            if (periodLength != null) {
                violations.add(invalidTerm(fieldPrefix, "periodLength", onlyRecurring.formatted("a periodLength")));
            }
            if (paymentCount != null) {
                violations.add(invalidTerm(fieldPrefix, "paymentCount", onlyRecurring.formatted("a paymentCount")));
            }
        }
        if (chargeType == ChargeType.USAGE && usageUnit == null) {
            violations.add(invalidTerm(fieldPrefix, "usageUnit", "a USAGE charge needs a usageUnit"));
        } else if (chargeType != ChargeType.USAGE && usageUnit != null) {
            violations.add(invalidTerm(fieldPrefix, "usageUnit",
                    "only a USAGE charge has a usageUnit; this charge is " + chargeType));
        }
        return violations;
    }

    /**
     * The validity checks of product_price, plus "not in the past" (section 9). {@code validFrom}
     * is the version's effective start.
     */
    public static List<Violation> versionViolations(Instant validFrom, Instant validTo, Instant now,
            String fieldPrefix) {
        List<Violation> violations = new ArrayList<>();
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

    /** The warning for a sale that ends when no regular price of its charge is in effect. */
    public static Violation noRegularPriceAfterSale(String productId, String chargeId, Instant validTo,
            String field) {
        return new Violation(NO_REGULAR_PRICE_AFTER_SALE, field,
                "no regular price of charge " + chargeId + " of " + productId + " is in effect at " + validTo
                        + ", when the sale ends; the charge has no price from then until a regular price starts");
    }

    private static Violation invalidTerm(String fieldPrefix, String field, String message) {
        return new Violation(INVALID_CHARGE_TERMS, fieldPrefix + field, message);
    }
}
