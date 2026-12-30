package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.BundleProduct;
import com.catalog_service.demo.catalog.model.BundleProductId;

public interface BundleProductRepository extends JpaRepository<BundleProduct, BundleProductId> {

    /** Every product placement of a package, across all its bundles, in one query (section 7). */
    List<BundleProduct> findByIdPackageId(String packageId);
}
