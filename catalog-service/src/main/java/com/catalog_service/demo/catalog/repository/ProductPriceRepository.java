package com.catalog_service.demo.catalog.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;

/**
 * Price versions. Everything but the bulk read is per charge of a product
 * ({@code productId}, {@code chargeId}), because each charge is versioned on its own
 * (docs/catalog-redesign.md, section 9).
 */
public interface ProductPriceRepository extends JpaRepository<ProductPrice, Long> {

    /** Every price version of a package's products, in one query. */
    List<ProductPrice> findByProductIdIn(Collection<String> productIds);

    /** One version of the charge, if the product has the charge; every version has the charge's terms. */
    Optional<ProductPrice> findFirstByProductIdAndChargeId(String productId, String chargeId);

    /**
     * The charge's open-ended version of one kind (valid_to null). Only REGULAR versions can be
     * open-ended, and the EXCLUDE constraint allows at most one per charge.
     */
    Optional<ProductPrice> findByProductIdAndChargeIdAndKindAndValidToIsNull(String productId, String chargeId,
            PriceKind kind);

    /**
     * The charge's versions whose period {@code [validFrom, validTo)} contains {@code at}: at most
     * one per kind (the EXCLUDE constraint).
     */
    @Query("""
            SELECT p FROM ProductPrice p
            WHERE p.productId = :productId AND p.chargeId = :chargeId
              AND p.validFrom <= :at AND (p.validTo IS NULL OR p.validTo > :at)
            """)
    List<ProductPrice> findCovering(@Param("productId") String productId, @Param("chargeId") String chargeId,
            @Param("at") Instant at);

    /**
     * The price in effect for the charge at {@code at} (docs/catalog-redesign.md, section 9): the
     * SALE covering {@code at} if there is one, else the REGULAR version covering it, else none.
     */
    default Optional<ProductPrice> findInEffect(String productId, String chargeId, Instant at) {
        List<ProductPrice> covering = findCovering(productId, chargeId, at);
        return covering.stream().filter(price -> price.getKind() == PriceKind.SALE).findFirst()
                .or(() -> covering.stream().filter(price -> price.getKind() == PriceKind.REGULAR).findFirst());
    }
}
