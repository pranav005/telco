package com.catalog_service.demo.catalog.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.CatalogPackage;

public interface CatalogPackageRepository extends JpaRepository<CatalogPackage, String> {
}
