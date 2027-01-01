package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.PackageBundle;

public interface PackageBundleRepository extends JpaRepository<PackageBundle, Long> {

    /** Every bundle row of a package version's tree, at any depth, in one query (section 7). */
    List<PackageBundle> findByPackageIdAndReleaseId(String packageId, String releaseId);
}
