package com.catalog_service.demo.catalog.admin.definition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.DefinitionOutcome;
import com.catalog_service.demo.catalog.model.PriceKind;

/**
 * The answer to {@code PUT /admin/package-definitions/{packageId}} (docs/catalog-redesign.md,
 * section 15, step 4): what applying the definition did, or with {@code dryRun} would do, and
 * {@code warnings}, in the same shape as error violations: the publish rules (S1-S10) that
 * {@code activate} would currently reject, and {@code NO_REGULAR_PRICE_AFTER_SALE}. Always present,
 * empty when there is nothing to report.
 *
 * @param created products and bundles the apply inserts, in insert (business-ID) order, and the
 *        price versions it inserts for them, as they end up stored
 * @param reused existing catalog products and bundles the package refers to
 * @param replaced for an existing DRAFT package, whether its name and its tree (its
 *        {@code package_bundle} and {@code bundle_product} rows) were replaced
 */
public record DefinitionReport(String packageId, DefinitionOutcome outcome, boolean dryRun, Created created,
        Reused reused, Replaced replaced, List<Violation> warnings) {

    public DefinitionReport {
        warnings = List.copyOf(warnings);
    }

    public record Created(List<String> products, List<String> bundles, List<CreatedPrice> prices) {

        public Created {
            products = List.copyOf(products);
            bundles = List.copyOf(bundles);
            prices = List.copyOf(prices);
        }
    }

    public record Reused(List<String> products, List<String> bundles) {

        public Reused {
            products = List.copyOf(products);
            bundles = List.copyOf(bundles);
        }
    }

    public record Replaced(boolean name, boolean tree) {
    }

    /** A price version the apply inserts. {@code validTo} is where it ends once all are stored; null is open-ended. */
    public record CreatedPrice(String productId, PriceKind kind, ChargeType chargeType, BigDecimal amount,
            String currency, Integer installments, Instant validFrom, Instant validTo) {
    }
}
