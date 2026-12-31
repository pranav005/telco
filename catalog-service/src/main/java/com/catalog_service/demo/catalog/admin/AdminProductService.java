package com.catalog_service.demo.catalog.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import java.sql.SQLException;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductAttribute;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.ProductAttributeRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Creates products with their attributes and adds price versions (docs/catalog-redesign.md,
 * sections 8 and 9). Rules that only need the request (and the product's type) are checked first
 * and reported together as 422; conflicts with stored rows (a taken business ID, an overlapping
 * price of the same kind) are left to the database constraints and reported as 409.
 */
@Service
public class AdminProductService {

    /**
     * Stored in product_price.created_by. Admin authentication is out of scope (section 14), so
     * there is no caller identity yet; replace this with the authenticated admin when it exists.
     */
    static final String CREATED_BY = "unauthenticated-admin";

    /** Postgres SQLSTATE unique_violation. */
    private static final String UNIQUE_VIOLATION = "23505";
    /**
     * Postgres SQLSTATE exclusion_violation; product_price has one EXCLUDE constraint, the overlap
     * rule per kind, so the clash is always with a version of the request's kind.
     */
    private static final String EXCLUSION_VIOLATION = "23P01";
    private static final String UNIQUE_PRODUCT_ID = "uq_product_product_id";

    private final CatalogProductRepository products;
    private final ProductAttributeRepository attributes;
    private final ProductPriceRepository prices;
    private final Clock clock;

    public AdminProductService(CatalogProductRepository products, ProductAttributeRepository attributes,
            ProductPriceRepository prices, Clock clock) {
        this.products = products;
        this.attributes = attributes;
        this.prices = prices;
        this.clock = clock;
    }

    @Transactional
    public ProductResponse createProduct(CreateProductRequest request) {
        List<AttributeEntry> entries = request.attributesOrEmpty();
        List<Violation> violations = repeatedAttributeNames(entries);
        if (!violations.isEmpty()) {
            throw AdminApiException.unprocessable("Product " + request.productId() + " breaks catalog rules",
                    violations);
        }

        try {
            products.saveAndFlush(new CatalogProduct(request.productId(), request.name(), request.productType()));
        } catch (DataIntegrityViolationException e) {
            if (isUniqueViolationOf(e, UNIQUE_PRODUCT_ID)) {
                throw AdminApiException.conflict("Product " + request.productId() + " already exists",
                        new Violation("DUPLICATE_PRODUCT_ID", "productId",
                                "a product with business ID " + request.productId() + " already exists"));
            }
            throw e;
        }
        attributes.saveAll(entries.stream()
                .map(entry -> new ProductAttribute(request.productId(), entry.name(), entry.value()))
                .toList());

        return new ProductResponse(request.productId(), request.name(), request.productType(), entries);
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

        // Whole microseconds, like timestamptz, so the instant compared here is the one stored.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant validFrom = request.validFrom() == null ? now : request.validFrom();
        PriceKind kind = request.validTo() == null ? PriceKind.REGULAR : PriceKind.SALE;

        List<Violation> violations = priceRuleViolations(product, request, validFrom, now);
        if (!violations.isEmpty()) {
            throw AdminApiException.unprocessable("Price version for " + productId + " breaks catalog rules",
                    violations);
        }

        if (kind == PriceKind.REGULAR) {
            prices.findByProductIdAndKindAndValidToIsNull(productId, PriceKind.REGULAR)
                    .filter(current -> current.getValidFrom().isBefore(validFrom))
                    .ifPresent(current -> {
                        current.closeAt(validFrom);
                        // Write the close before the insert: the EXCLUDE constraint is checked per statement.
                        prices.flush();
                    });
        }

        ProductPrice saved;
        try {
            saved = prices.saveAndFlush(new ProductPrice(productId, kind, request.chargeType(), request.amount(),
                    request.currency(), request.installments(), validFrom, request.validTo(), CREATED_BY));
        } catch (DataIntegrityViolationException e) {
            if (EXCLUSION_VIOLATION.equals(sqlState(e))) {
                throw overlap(productId, kind, validFrom, request.validTo());
            }
            throw e;
        }

        List<Violation> warnings = new ArrayList<>();
        if (kind == PriceKind.SALE && !regularPriceCovers(productId, request.validTo())) {
            warnings.add(new Violation("NO_REGULAR_PRICE_AFTER_SALE", "validTo",
                    "no regular price of " + productId + " is in effect at " + request.validTo()
                            + ", when the sale ends; the product has no price from then until a regular"
                            + " price starts"));
        }
        return PriceVersionResponse.from(saved, warnings);
    }

    /** The 409 for a version that overlaps a stored version of the same kind. */
    private static AdminApiException overlap(String productId, PriceKind kind, Instant validFrom, Instant validTo) {
        String period = "[" + validFrom + ", " + (validTo == null ? "open" : validTo) + ")";
        if (kind == PriceKind.SALE) {
            return AdminApiException.conflict("Sale " + period + " overlaps a stored sale of " + productId,
                    new Violation("SALE_OVERLAP", "validFrom",
                            "the sale " + period + " overlaps another sale of " + productId
                                    + "; a product has at most one sale at any instant, and stored sales are"
                                    + " never rewritten"));
        }
        return AdminApiException.conflict("Price version " + period + " overlaps a stored regular version of "
                + productId,
                new Violation("PRICE_OVERLAP", "validFrom",
                        "the period " + period + " overlaps an existing regular price version of " + productId
                                + "; only an open-ended regular version that starts before validFrom is closed"
                                + " automatically, and stored versions are never rewritten"));
    }

    private boolean regularPriceCovers(String productId, Instant at) {
        return prices.findCovering(productId, at).stream().anyMatch(price -> price.getKind() == PriceKind.REGULAR);
    }

    private static List<Violation> repeatedAttributeNames(List<AttributeEntry> entries) {
        List<Violation> violations = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < entries.size(); i++) {
            String name = entries.get(i).name();
            if (!seen.add(name)) {
                violations.add(new Violation("DUPLICATE_ATTRIBUTE", "attributes[" + i + "].name",
                        "attribute " + name + " appears more than once"));
            }
        }
        return violations;
    }

    /**
     * The checks of product_price that span fields, plus "PAYMENT products only" and "not in the
     * past" (sections 8 and 9). {@code validFrom} is the version's effective start.
     */
    private static List<Violation> priceRuleViolations(CatalogProduct product, AddPriceRequest request,
            Instant validFrom, Instant now) {
        List<Violation> violations = new ArrayList<>();
        if (product.getProductType() != CatalogProductType.PAYMENT) {
            violations.add(new Violation("NOT_PAYMENT_PRODUCT", null, "only PAYMENT products have prices; "
                    + product.getProductId() + " is " + product.getProductType()));
        }
        if (request.chargeType() == ChargeType.ONE_TIME && request.installments() != null) {
            violations.add(new Violation("ONE_TIME_WITH_INSTALLMENTS", "installments",
                    "a ONE_TIME charge has no installments"));
        }
        if (validFrom.isBefore(now)) {
            violations.add(new Violation("VALID_FROM_IN_PAST", "validFrom",
                    "validFrom " + validFrom + " is before the current time " + now
                            + "; a price version may not start in the past"));
        }
        if (request.validTo() != null && !request.validTo().isAfter(validFrom)) {
            violations.add(new Violation("VALID_TO_NOT_AFTER_VALID_FROM", "validTo",
                    "validTo must be after validFrom"));
        }
        return violations;
    }

    private static boolean isUniqueViolationOf(DataIntegrityViolationException e, String constraint) {
        ConstraintViolationException hibernate = find(e, ConstraintViolationException.class);
        return UNIQUE_VIOLATION.equals(sqlState(e)) && hibernate != null
                && constraint.equals(hibernate.getConstraintName());
    }

    private static String sqlState(Throwable e) {
        SQLException sql = find(e, SQLException.class);
        return sql == null ? null : sql.getSQLState();
    }

    private static <T extends Throwable> T find(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}
