package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.catalog_service.demo.catalog.model.BundleProduct;

public interface BundleProductRepository extends JpaRepository<BundleProduct, Long> {

    /** Every product placement of a package, across all its bundles, in one query (section 7). */
    List<BundleProduct> findByPackageId(String packageId);

    /** Deletes every product placement of a package in one statement; the products themselves stay. */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM BundleProduct bp WHERE bp.packageId = :packageId")
    int deleteByPackageId(@Param("packageId") String packageId);
}
