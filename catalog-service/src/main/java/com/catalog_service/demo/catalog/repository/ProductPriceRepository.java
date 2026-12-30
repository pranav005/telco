package com.catalog_service.demo.catalog.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.ProductPrice;

public interface ProductPriceRepository extends JpaRepository<ProductPrice, Long> {

    /** Every price version of a package's products, in one query. */
    List<ProductPrice> findByProductIdIn(Collection<String> productIds);
}
