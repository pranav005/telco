package com.catalog_service.demo.catalog.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.CatalogProduct;

public interface CatalogProductRepository extends JpaRepository<CatalogProduct, Long> {

    Optional<CatalogProduct> findByProductId(String productId);

    /** The products of a package, by their business IDs, in one query. */
    List<CatalogProduct> findByProductIdIn(Collection<String> productIds);
}
