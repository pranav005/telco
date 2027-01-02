package com.catalog_service.demo.catalog.release.workbook;

import static com.catalog_service.demo.catalog.release.workbook.WorkbookDefinitions.cell;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookDefinitions.wholeRow;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.PRICING;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.PRODUCT_OFFERING_PRICE;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import com.catalog_service.demo.catalog.admin.PriceRules;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.release.definition.ChargeDefinition;
import com.catalog_service.demo.catalog.release.definition.ChargeDefinition.PriceVersion;

/**
 * The charges of a release workbook: the {@code Pricing} and {@code Product Offering Price} rows and
 * their 422 rules (docs/catalog-redesign.md, section 15), after the rules of
 * {@link WorkbookDefinitions} and in the same style. A price version is checked as
 * {@code POST /admin/products/{productId}/prices} checks it ({@link PriceRules}), with an empty
 * {@code valid_from} standing for the upload time {@code now}.
 */
final class WorkbookCharges {

    static final String INCONSISTENT_CHARGE = "INCONSISTENT_CHARGE";
    static final String DUPLICATE_CHARGE = "DUPLICATE_CHARGE";
    static final String UNREFERENCED_CHARGE = "UNREFERENCED_CHARGE";

    /** The column of each charge term that {@link PriceRules} names by its API field. */
    private static final Map<String, String> TERM_COLUMNS = Map.of("period", "period",
            "periodLength", "period_length", "paymentCount", "payment_count", "usageUnit", "usage_unit");
    private static final Map<String, String> DATE_COLUMNS = Map.of("validFrom", "valid_from", "validTo", "valid_to");

    private final WorkbookRows rows;
    private final Instant now;
    private final Set<String> placedProducts;
    private final Map<String, ProductOfferingRow> firstProductRows;
    private final Set<String> unreferencedProducts;
    private final List<Violation> violations;
    /** The Pricing rows of each charge, in row order; the first gives the charge's terms. */
    private final Map<String, List<PricingRow>> chargeRows = new HashMap<>();
    /** Row numbers of the Pricing rows with an error of their own, which are no price version. */
    private final Set<Integer> failedRows = new HashSet<>();
    /** The charges of each placed product, from its error-free Product Offering Price rows. */
    private final Map<String, List<String>> productCharges = new HashMap<>();
    /** The charges of placed products, in business-ID order. */
    private final Set<String> usedCharges = new TreeSet<>();

    WorkbookCharges(WorkbookRows rows, Instant now, Set<String> placedProducts,
            Map<String, ProductOfferingRow> firstProductRows, Set<String> unreferencedProducts,
            List<Violation> violations) {
        this.rows = rows;
        this.now = now;
        this.placedProducts = placedProducts;
        this.firstProductRows = firstProductRows;
        this.unreferencedProducts = unreferencedProducts;
        this.violations = violations;
        rows.pricing().forEach(row -> chargeRows.computeIfAbsent(row.chargeId(), id -> new ArrayList<>()).add(row));
    }

    void check() {
        terms();
        versions();
        Set<String> named = productOfferingPrices();
        unreferenced(named);
    }

    /** The charges of a placed product, in Product Offering Price row order. */
    List<String> chargeIds(String productId) {
        return productCharges.getOrDefault(productId, List.of());
    }

    /** Rule 13: the charges of the placed products, each once, in business-ID order. */
    Map<String, ChargeDefinition> charges() {
        Map<String, ChargeDefinition> charges = new LinkedHashMap<>();
        for (String chargeId : usedCharges) {
            List<PricingRow> charge = chargeRows.get(chargeId);
            PricingRow first = charge.getFirst();
            List<PriceVersion> versions = charge.stream()
                    .filter(row -> !failedRows.contains(row.row()))
                    .map(row -> new PriceVersion(row.amount(), row.validFrom(), row.validTo(),
                            wholeRow(PRICING, row.row())))
                    .toList();
            charges.put(chargeId, new ChargeDefinition(chargeId, first.chargeType(), first.period(),
                    first.periodLength(), first.paymentCount(), first.usageUnit(), first.currency(), versions));
        }
        return charges;
    }

    /**
     * Rule 9: a charge's first row gives its terms, which fit its charge type, and every later row has
     * the same terms.
     */
    private void terms() {
        for (PricingRow row : rows.pricing()) {
            PricingRow first = chargeRows.get(row.chargeId()).getFirst();
            if (row == first) {
                for (Violation violation : PriceRules.chargeTermsViolations(row.chargeType(), row.period(),
                        row.periodLength(), row.paymentCount(), row.usageUnit(), "")) {
                    violation(violation.rule(), cell(PRICING, row.row(), TERM_COLUMNS.get(violation.field())),
                            violation.message());
                }
                continue;
            }
            // In column order, so a row's errors read left to right.
            sameTerm(row, first, "charge_type", first.chargeType(), row.chargeType());
            sameTerm(row, first, "period", first.period(), row.period());
            sameTerm(row, first, "period_length", first.periodLength(), row.periodLength());
            sameTerm(row, first, "payment_count", first.paymentCount(), row.paymentCount());
            sameTerm(row, first, "usage_unit", first.usageUnit(), row.usageUnit());
            sameTerm(row, first, "currency", first.currency(), row.currency());
        }
    }

    private void sameTerm(PricingRow row, PricingRow first, String column, Object firstValue, Object value) {
        if (!Objects.equals(firstValue, value)) {
            rowError(row, INCONSISTENT_CHARGE, cell(PRICING, row.row(), column), "charge " + row.chargeId()
                    + " has " + column + " " + shown(firstValue) + " on row " + first.row() + ", not " + shown(value));
        }
    }

    private static String shown(Object value) {
        return value == null ? "(empty)" : value.toString();
    }

    /**
     * Rule 10: every row is a price version that passes the price API's checks, and within one charge
     * no two regular prices start at the same time and no two sales overlap.
     */
    private void versions() {
        // Regular prices by charge and start, so a repeated start is one lookup.
        Map<String, Map<Instant, PricingRow>> regularPrices = new HashMap<>();
        Map<String, List<PricingRow>> sales = new HashMap<>();
        for (PricingRow row : rows.pricing()) {
            Instant from = effectiveFrom(row);
            boolean datesInOrder = true;
            for (Violation violation : PriceRules.versionViolations(from, row.validTo(), now, "")) {
                rowError(row, violation.rule(), cell(PRICING, row.row(), DATE_COLUMNS.get(violation.field())),
                        violation.message());
                datesInOrder &= !violation.rule().equals(PriceRules.VALID_TO_NOT_AFTER_VALID_FROM);
            }
            if (!datesInOrder) {
                continue;
            }
            if (PriceRules.kindOf(row.validTo()) == PriceKind.REGULAR) {
                Map<Instant, PricingRow> starts = regularPrices.computeIfAbsent(row.chargeId(), id -> new HashMap<>());
                Optional.ofNullable(starts.putIfAbsent(from, row)).ifPresent(other -> rowError(row,
                        PriceRules.PRICE_OVERLAP,
                        row.validFrom() == null ? wholeRow(PRICING, row.row()) : cell(PRICING, row.row(), "valid_from"),
                        "charge " + row.chargeId() + " already has a regular price starting at the same time, on row "
                                + other.row()));
            } else {
                List<PricingRow> earlier = sales.computeIfAbsent(row.chargeId(), id -> new ArrayList<>());
                first(earlier, other -> from.isBefore(other.validTo()) && effectiveFrom(other).isBefore(row.validTo()))
                        .ifPresent(other -> rowError(row, PriceRules.SALE_OVERLAP, wholeRow(PRICING, row.row()),
                                "charge " + row.chargeId() + " already has a sale at this time, on row " + other.row()));
                earlier.add(row);
            }
        }
    }

    private Instant effectiveFrom(PricingRow row) {
        return row.validFrom() == null ? now : row.validFrom();
    }

    private static Optional<PricingRow> first(List<PricingRow> rows, Predicate<PricingRow> test) {
        return rows.stream().filter(test).findFirst();
    }

    /**
     * Rule 11: a Product Offering Price row gives a new PAYMENT product of some package a charge of
     * Pricing, once. A row with an error gives its product nothing. Returns every charge some row names.
     */
    private Set<String> productOfferingPrices() {
        Set<String> named = new HashSet<>();
        Set<List<String>> links = new HashSet<>();
        for (ProductOfferingPriceRow row : rows.productOfferingPrices()) {
            named.add(row.chargeId());
            int before = violations.size();
            ProductOfferingRow product = firstProductRows.get(row.productId());
            if (product == null) {
                violation(WorkbookDefinitions.UNKNOWN_PRODUCT, cell(PRODUCT_OFFERING_PRICE, row.row(), "product_id"),
                        "product " + row.productId() + " is in no Product Offering row");
            }
            if (!chargeRows.containsKey(row.chargeId())) {
                violation(PriceRules.UNKNOWN_CHARGE, cell(PRODUCT_OFFERING_PRICE, row.row(), "charge_id"),
                        "charge " + row.chargeId() + " is in no Pricing row");
            }
            if (!links.add(List.of(row.productId(), row.chargeId()))) {
                violation(DUPLICATE_CHARGE, cell(PRODUCT_OFFERING_PRICE, row.row(), "charge_id"),
                        "product " + row.productId() + " already has the charge " + row.chargeId());
            }
            if (unreferencedProducts.contains(row.productId())) {
                violations.add(WorkbookDefinitions.unreferencedProduct(wholeRow(PRODUCT_OFFERING_PRICE, row.row()),
                        row.productId()));
            }
            if (product != null) {
                violations.addAll(PriceRules.paymentProductOnly(row.productId(), product.productType(),
                        cell(PRODUCT_OFFERING_PRICE, row.row(), "product_id")));
            }
            if (violations.size() == before && placedProducts.contains(row.productId())) {
                productCharges.computeIfAbsent(row.productId(), id -> new ArrayList<>()).add(row.chargeId());
                usedCharges.add(row.chargeId());
            }
        }
        return named;
    }

    /** Rule 12: every charge is named by a Product Offering Price row. */
    private void unreferenced(Set<String> named) {
        for (PricingRow row : rows.pricing()) {
            if (!named.contains(row.chargeId())) {
                violation(UNREFERENCED_CHARGE, wholeRow(PRICING, row.row()),
                        "charge " + row.chargeId() + " is used by no product: no Product Offering Price row names it");
            }
        }
    }

    private void rowError(PricingRow row, String rule, String field, String message) {
        failedRows.add(row.row());
        violation(rule, field, message);
    }

    private void violation(String rule, String field, String message) {
        violations.add(new Violation(rule, field, message));
    }
}
