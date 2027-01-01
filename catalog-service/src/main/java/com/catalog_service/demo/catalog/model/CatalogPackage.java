package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * One version of what the customer buys, for example version 2 of PKG_IPHONE_17_BLUE. Table
 * {@code package}, one row per version; {@code (packageId, releaseId)} also names the version.
 */
@Entity(name = "CatalogPackage")
@Table(name = "package", uniqueConstraints = {
        @UniqueConstraint(name = "uq_package_version", columnNames = {"package_id", "version"}),
        @UniqueConstraint(name = "uq_package_release", columnNames = {"package_id", "release_id"})})
public class CatalogPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Business ID, shared by every version; references from other tables use it. */
    @Column(name = "package_id", nullable = false, updatable = false, length = 64)
    private String packageId;

    @Column(name = "version", nullable = false, updatable = false)
    private int version;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CatalogPackage() {
    }

    public CatalogPackage(String packageId, int version, String name, String releaseId) {
        this.packageId = packageId;
        this.version = version;
        this.name = name;
        this.releaseId = releaseId;
    }

    public Long getId() {
        return id;
    }

    public String getPackageId() {
        return packageId;
    }

    public int getVersion() {
        return version;
    }

    public String getName() {
        return name;
    }

    public String getReleaseId() {
        return releaseId;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
