package com.catalog_service.demo.catalog.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.catalog_service.demo.catalog.model.Release;

public interface ReleaseRepository extends JpaRepository<Release, Long> {

    Optional<Release> findByReleaseId(String releaseId);
}
