package com.catalog_service.demo.catalog.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Adds price versions to products (docs/catalog-redesign.md, sections 8 and 9). Rules that only
 * need the request (and the product's type) are checked first and reported together as 422; an
 * overlap with a stored price of the same kind is left to the database constraint and reported as
 * 409.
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
     * Adds a price version (docs/catalog-redesign.md, section 9). It starts at {@code validFrom},
     * or now when that is omitted, and may not start in the past. Its kind is inferred: a
     * {@code validTo} makes it a SALE, none a REGULAR version.
     *
     * <p>A REGULAR version first closes the product's open-ended REGULAR version at its start, when
     * that one starts earlier, in the same transaction. A SALE changes nothing already stored: it
     * is laid over the regular price, which is therefore in effect again when the sale ends. Any
     * overlap left with a version of the same kind is rejected by the EXCLUDE constraint (409).
     * A SALE with no REGULAR version in effect at its end is stored with a
     * {@code NO_REGULAR_PRICE_AFTER_SALE} warning.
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

        List<Violation> violations = new ArrayList<>(
                PriceRules.paymentProductOnly(productId, product.getProductType(), null));
        violations.addAll(PriceRules.versionViolations(request.chargeType(), request.installments(), validFrom,
                request.validTo(), now, ""));
        if (!violations.isEmpty()) {
            throw AdminApiException.unprocessable("Price version for " + productId + " breaks catalog rules",
                    violations);
        }

        ProductPrice saved = priceWriter.insert(productId, kind, request.chargeType(), request.amount(),
                request.currency(), request.installments(), validFrom, request.validTo(), CREATED_BY);

        List<Violation> warnings = new ArrayList<>();
        if (kind == PriceKind.SALE && !regularPriceCovers(productId, request.validTo())) {
            warnings.add(PriceRules.noRegularPriceAfterSale(productId, request.validTo(), "validTo"));
        }
        return PriceVersionResponse.from(saved, warnings);
    }

    private boolean regularPriceCovers(String productId, Instant at) {
        return prices.findCovering(productId, at).stream().anyMatch(price -> price.getKind() == PriceKind.REGULAR);
    }
}
