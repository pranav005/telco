package com.catalog_service.demo.catalog.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.CatalogBundle;

public interface CatalogBundleRepository extends JpaRepository<CatalogBundle, Long> {

    Optional<CatalogBundle> findByBundleId(String bundleId);

    /** The bundles of a package, by their business IDs, in one query. */
    List<CatalogBundle> findByBundleIdIn(Collection<String> bundleIds);
}
