package com.catalog_service.demo.catalog.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.CatalogProduct;

public interface CatalogProductRepository extends JpaRepository<CatalogProduct, String> {
}
