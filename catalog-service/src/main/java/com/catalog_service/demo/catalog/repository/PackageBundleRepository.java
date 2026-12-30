package com.catalog_service.demo.catalog.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.PackageBundle;
import com.catalog_service.demo.catalog.model.PackageBundleId;

public interface PackageBundleRepository extends JpaRepository<PackageBundle, PackageBundleId> {

    /** Every bundle row of a package's tree, at any depth, in one query (section 7). */
    List<PackageBundle> findByIdPackageId(String packageId);
}
