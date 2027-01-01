package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.BundleProduct;

public interface BundleProductRepository extends JpaRepository<BundleProduct, Long> {

    /** Every product placement of a package version, across all its bundles, in one query (section 7). */
    List<BundleProduct> findByPackageIdAndReleaseId(String packageId, String releaseId);
}
