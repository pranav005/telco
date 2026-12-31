package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.catalog_service.demo.catalog.model.PackageBundle;

public interface PackageBundleRepository extends JpaRepository<PackageBundle, Long> {

    /** Every bundle row of a package's tree, at any depth, in one query (section 7). */
    List<PackageBundle> findByPackageId(String packageId);

    /**
     * Deletes every bundle row of a package's tree in one statement, so the self-referencing
     * parent key never sees a child without its parent. Products and bundles themselves are shared
     * catalog items and stay.
     */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PackageBundle pb WHERE pb.packageId = :packageId")
    int deleteByPackageId(@Param("packageId") String packageId);
}
