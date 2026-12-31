package com.catalog_service.demo.catalog.admin;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Stores a price version the way section 9 of docs/catalog-redesign.md applies it, for the price
 * API and for package definitions alike. Callers check the rules first and run inside their
 * transaction, holding the product's lock or having just created the product.
 */
@Component
public class PriceVersionWriter {

    private final ProductPriceRepository prices;

    public PriceVersionWriter(ProductPriceRepository prices) {
        this.prices = prices;
    }

    /**
     * Inserts a version. A REGULAR version first closes the product's open-ended REGULAR version at
     * its start, when that one starts earlier. A SALE changes nothing already stored. An overlap
     * left with a version of the same kind is rejected by the EXCLUDE constraint and reported as
     * 409 {@code PRICE_OVERLAP} or {@code SALE_OVERLAP}.
     */
    public ProductPrice insert(String productId, PriceKind kind, ChargeType chargeType, BigDecimal amount,
            String currency, Integer installments, Instant validFrom, Instant validTo, String createdBy) {
        if (kind == PriceKind.REGULAR) {
            prices.findByProductIdAndKindAndValidToIsNull(productId, PriceKind.REGULAR)
                    .filter(current -> current.getValidFrom().isBefore(validFrom))
                    .ifPresent(current -> {
                        current.closeAt(validFrom);
                        // Write the close before the insert: the EXCLUDE constraint is checked per statement.
                        prices.flush();
                    });
        }
        try {
            return prices.saveAndFlush(new ProductPrice(productId, kind, chargeType, amount, currency, installments,
                    validFrom, validTo, createdBy));
        } catch (DataIntegrityViolationException e) {
            // product_price has one EXCLUDE constraint, the overlap rule per kind, so the clash is
            // always with a version of this version's kind.
            if (DatabaseErrors.EXCLUSION_VIOLATION.equals(DatabaseErrors.sqlState(e))) {
                throw overlap(productId, kind, validFrom, validTo);
            }
            throw e;
        }
    }

    /** The 409 for a version that overlaps a stored version of the same kind. */
    private static AdminApiException overlap(String productId, PriceKind kind, Instant validFrom, Instant validTo) {
        String period = "[" + validFrom + ", " + (validTo == null ? "open" : validTo) + ")";
        if (kind == PriceKind.SALE) {
            return AdminApiException.conflict("Sale " + period + " overlaps a stored sale of " + productId,
                    new Violation(PriceRules.SALE_OVERLAP, "validFrom",
                            "the sale " + period + " overlaps another sale of " + productId
                                    + "; a product has at most one sale at any instant, and stored sales are"
                                    + " never rewritten"));
        }
        return AdminApiException.conflict("Price version " + period + " overlaps a stored regular version of "
                + productId,
                new Violation(PriceRules.PRICE_OVERLAP, "validFrom",
                        "the period " + period + " overlaps an existing regular price version of " + productId
                                + "; only an open-ended regular version that starts before validFrom is closed"
                                + " automatically, and stored versions are never rewritten"));
    }
}
