package com.catalog_service.demo.catalog.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.CatalogPackage;

public interface CatalogPackageRepository extends JpaRepository<CatalogPackage, Long> {

    /** One version of a package: a release holds at most one version of each package. */
    Optional<CatalogPackage> findByPackageIdAndReleaseId(String packageId, String releaseId);
}
