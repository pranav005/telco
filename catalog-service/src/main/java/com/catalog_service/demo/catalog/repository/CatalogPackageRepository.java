package com.catalog_service.demo.catalog.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.catalog_service.demo.catalog.model.CatalogPackage;

import jakarta.persistence.LockModeType;

public interface CatalogPackageRepository extends JpaRepository<CatalogPackage, Long> {

    Optional<CatalogPackage> findByPackageId(String packageId);

    /**
     * The package, locked ({@code SELECT ... FOR UPDATE}) until the transaction ends. Applying a
     * definition takes this lock, and activate and retire (step 5) are to take the same one, so a
     * package cannot change status between a definition's checks and its writes (section 15).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CatalogPackage> findForUpdateByPackageId(String packageId);
}
