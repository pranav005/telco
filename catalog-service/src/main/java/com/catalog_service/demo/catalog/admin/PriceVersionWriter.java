package com.catalog_service.demo.catalog.admin;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Stores a price version the way section 9 of docs/catalog-redesign.md applies it, for the price
 * API and for the prices of an uploaded release (section 15) alike. Callers check the rules first
 * and run inside their transaction, holding the product's lock or having just created the product.
 */
@Component
public class PriceVersionWriter {

    private final ProductPriceRepository prices;

    public PriceVersionWriter(ProductPriceRepository prices) {
        this.prices = prices;
    }

    /**
     * Inserts {@code version}, a new version of its charge. A REGULAR version first closes the
     * charge's open-ended REGULAR version at its start, when that one starts earlier; other charges
     * are never touched. A SALE changes nothing already stored. An overlap left with a version of
     * the same charge and kind is rejected by the EXCLUDE constraint and reported as 409
     * {@code PRICE_OVERLAP} or {@code SALE_OVERLAP}.
     */
    public ProductPrice insert(ProductPrice version) {
        String productId = version.getProductId();
        String chargeId = version.getChargeId();
        Instant validFrom = version.getValidFrom();
        if (version.getKind() == PriceKind.REGULAR) {
            prices.findByProductIdAndChargeIdAndKindAndValidToIsNull(productId, chargeId, PriceKind.REGULAR)
                    .filter(current -> current.getValidFrom().isBefore(validFrom))
                    .ifPresent(current -> {
                        current.closeAt(validFrom);
                        // Write the close before the insert: the EXCLUDE constraint is checked per statement.
                        prices.flush();
                    });
        }
        try {
            return prices.saveAndFlush(version);
        } catch (DataIntegrityViolationException e) {
            // product_price has one EXCLUDE constraint, the overlap rule per charge and kind, so the
            // clash is always with a version of this version's charge and kind.
            if (DatabaseErrors.EXCLUSION_VIOLATION.equals(DatabaseErrors.sqlState(e))) {
                throw overlap(productId, chargeId, version.getKind(), validFrom, version.getValidTo());
            }
            throw e;
        }
    }

    /** The 409 for a version that overlaps a stored version of the same charge and kind. */
    private static AdminApiException overlap(String productId, String chargeId, PriceKind kind, Instant validFrom,
            Instant validTo) {
        String period = "[" + validFrom + ", " + (validTo == null ? "open" : validTo) + ")";
        String charge = "charge " + chargeId + " of " + productId;
        if (kind == PriceKind.SALE) {
            return AdminApiException.conflict("Sale " + period + " overlaps a stored sale of " + charge,
                    new Violation(PriceRules.SALE_OVERLAP, "validFrom",
                            "the sale " + period + " overlaps another sale of " + charge
                                    + "; a charge has at most one sale at any instant, and stored sales are"
                                    + " never rewritten"));
        }
        return AdminApiException.conflict("Price version " + period + " overlaps a stored regular version of "
                + charge,
                new Violation(PriceRules.PRICE_OVERLAP, "validFrom",
                        "the period " + period + " overlaps an existing regular price version of " + charge
                                + "; only an open-ended regular version that starts before validFrom is closed"
                                + " automatically, and stored versions are never rewritten"));
    }
}
