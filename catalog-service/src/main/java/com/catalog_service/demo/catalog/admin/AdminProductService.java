package com.catalog_service.demo.catalog.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Adds price versions to the charges of products (docs/catalog-redesign.md, sections 8 and 9).
 * Business rules (the product's type, the charge's terms fitting its type, the charge existing,
 * the dates) are checked first and reported together as 422; then conflicts with stored data: the
 * charge's stored terms (409), and an overlap with a stored price of the same charge and kind,
 * left to the database constraint (409).
 */
@Service
public class AdminProductService {

    /**
     * Stored in product_price.created_by. Admin authentication is out of scope (section 14), so
     * there is no caller identity yet; replace this with the authenticated admin when it exists.
     */
    static final String CREATED_BY = "unauthenticated-admin";

    private final CatalogProductRepository products;
    private final ProductPriceRepository prices;
    private final PriceVersionWriter priceWriter;
    private final Clock clock;

    public AdminProductService(CatalogProductRepository products, ProductPriceRepository prices,
            PriceVersionWriter priceWriter, Clock clock) {
        this.products = products;
        this.prices = prices;
        this.priceWriter = priceWriter;
        this.clock = clock;
    }

    /**
     * Adds a price version to one charge of a product (docs/catalog-redesign.md, section 9). The
     * product must already have the charge, because its charges come only from the release that
     * creates it, and the version keeps the charge's terms. It starts at {@code validFrom}, or now
     * when that is omitted, and may not start in the past. Its kind is inferred: a {@code validTo}
     * makes it a SALE, none a REGULAR version.
     *
     * <p>A REGULAR version first closes the charge's open-ended REGULAR version at its start, when
     * that one starts earlier, in the same transaction. A SALE changes nothing already stored: it
     * is laid over the regular price, which is therefore in effect again when the sale ends. Any
     * overlap left with a version of the same charge and kind is rejected by the EXCLUDE
     * constraint (409). A SALE with no REGULAR version of its charge in effect at its end is stored
     * with a {@code NO_REGULAR_PRICE_AFTER_SALE} warning.
     */
    @Transactional
    public PriceVersionResponse addPrice(String productId, AddPriceRequest request) {
        // Locks the product row: concurrent price changes to one product run one at a time.
        CatalogProduct product = products.findForUpdateByProductId(productId)
                .orElseThrow(() -> AdminApiException.notFound("Product " + productId + " does not exist",
                        new Violation("UNKNOWN_PRODUCT", null, "no product with business ID " + productId)));

        Instant now = PriceRules.now(clock);
        Instant validFrom = request.validFrom() == null ? now : request.validFrom();
        PriceKind kind = PriceRules.kindOf(request.validTo());

        String chargeId = request.chargeId();
        Optional<ProductPrice> charge = prices.findFirstByProductIdAndChargeId(productId, chargeId);

        List<Violation> violations = new ArrayList<>(
                PriceRules.paymentProductOnly(productId, product.getProductType(), null));
        violations.addAll(PriceRules.chargeTermsViolations(request.chargeType(), request.period(),
                request.periodLength(), request.paymentCount(), request.usageUnit(), ""));
        if (charge.isEmpty()) {
            violations.add(new Violation(PriceRules.UNKNOWN_CHARGE, "chargeId", productId + " has no charge "
                    + chargeId + "; a product's charges come only from the release that creates it"));
        }
        violations.addAll(PriceRules.versionViolations(validFrom, request.validTo(), now, ""));
        if (!violations.isEmpty()) {
            throw AdminApiException.unprocessable("Price version for " + productId + " breaks catalog rules",
                    violations);
        }

        List<Violation> differences = termsDifferences(charge.get(), request);
        if (!differences.isEmpty()) {
            throw AdminApiException.conflict("Price version for " + productId + " changes the terms of charge "
                    + chargeId, differences);
        }

        ProductPrice saved = priceWriter.insert(new ProductPrice(productId, chargeId, kind, request.chargeType(),
                request.period(), request.periodLength(), request.paymentCount(), request.usageUnit(),
                request.amount(), request.currency(), validFrom, request.validTo(), CREATED_BY));

        List<Violation> warnings = new ArrayList<>();
        if (kind == PriceKind.SALE && !regularPriceCovers(productId, chargeId, request.validTo())) {
            warnings.add(PriceRules.noRegularPriceAfterSale(productId, chargeId, request.validTo(), "validTo"));
        }
        return PriceVersionResponse.from(saved, warnings);
    }

    /**
     * A new version keeps its charge's terms and changes only the amount and dates (section 9): one
     * {@code CHARGE_TERMS_DIFFER} per term the request gives differently from the stored version.
     */
    private static List<Violation> termsDifferences(ProductPrice stored, AddPriceRequest request) {
        List<Violation> differences = new ArrayList<>();
        addIfDifferent(differences, "chargeType", stored.getChargeType(), request.chargeType());
        addIfDifferent(differences, "period", stored.getPeriod(), request.period());
        addIfDifferent(differences, "periodLength", stored.getPeriodLength(), request.periodLength());
        addIfDifferent(differences, "paymentCount", stored.getPaymentCount(), request.paymentCount());
        addIfDifferent(differences, "usageUnit", stored.getUsageUnit(), request.usageUnit());
        addIfDifferent(differences, "currency", stored.getCurrency(), request.currency());
        return differences;
    }

    private static void addIfDifferent(List<Violation> differences, String field, Object stored, Object requested) {
        if (!Objects.equals(stored, requested)) {
            differences.add(new Violation(PriceRules.CHARGE_TERMS_DIFFER, field, "the charge has " + field + " "
                    + Objects.toString(stored, "none") + ", not " + Objects.toString(requested, "none")
                    + "; a new price version keeps the charge's terms"));
        }
    }

    private boolean regularPriceCovers(String productId, String chargeId, Instant at) {
        return prices.findCovering(productId, chargeId, at).stream()
                .anyMatch(price -> price.getKind() == PriceKind.REGULAR);
    }
}
