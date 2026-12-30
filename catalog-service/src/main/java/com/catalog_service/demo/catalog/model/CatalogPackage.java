package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** What the customer buys, for example PKG_IPHONE_17_BLUE. Table {@code package}. */
@Entity(name = "CatalogPackage")
@Table(name = "package")
public class CatalogPackage extends AssignedIdEntity<String> {

    @Id
    @Column(name = "package_id", length = 64)
    private String packageId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private PackageStatus status;

    @Column(name = "activated_at")
    private Instant activatedAt;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp(source = SourceType.DB)
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CatalogPackage() {
    }

    /** A new package starts as {@link PackageStatus#DRAFT}. */
    public CatalogPackage(String packageId, String name) {
        this.packageId = packageId;
        this.name = name;
        this.status = PackageStatus.DRAFT;
    }

    @Override
    public String getId() {
        return packageId;
    }

    public String getPackageId() {
        return packageId;
    }

    public String getName() {
        return name;
    }

    public PackageStatus getStatus() {
        return status;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
