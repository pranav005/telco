package com.catalog_service.demo.catalog.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.ImportRunPackage;

public interface ImportRunPackageRepository extends JpaRepository<ImportRunPackage, Long> {
}
