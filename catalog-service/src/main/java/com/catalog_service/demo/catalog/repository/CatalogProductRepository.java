package com.catalog_service.demo.catalog.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.catalog_service.demo.catalog.model.CatalogProduct;

import jakarta.persistence.LockModeType;

public interface CatalogProductRepository extends JpaRepository<CatalogProduct, Long> {

    Optional<CatalogProduct> findByProductId(String productId);

    /**
     * The product, locked ({@code SELECT ... FOR UPDATE}) until the transaction ends, so changes
     * to one product's price versions run one at a time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CatalogProduct> findForUpdateByProductId(String productId);

    /** The products of a package, by their business IDs, in one query. */
    List<CatalogProduct> findByProductIdIn(Collection<String> productIds);
}
