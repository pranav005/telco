package com.catalog_service.demo.catalog.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.ProductAttribute;

public interface ProductAttributeRepository extends JpaRepository<ProductAttribute, Long> {

    /** The attributes of a package's products, in one query. */
    List<ProductAttribute> findByProductIdIn(Collection<String> productIds);
}
