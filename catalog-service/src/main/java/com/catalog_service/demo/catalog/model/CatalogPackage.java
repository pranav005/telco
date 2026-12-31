package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** What the customer buys, for example PKG_IPHONE_17_BLUE. Table {@code package}. */
@Entity(name = "CatalogPackage")
@Table(name = "package",
        uniqueConstraints = @UniqueConstraint(name = "uq_package_package_id", columnNames = "package_id"))
public class CatalogPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Business ID, unique and permanent; references from other tables use it. */
    @Column(name = "package_id", nullable = false, updatable = false, length = 64)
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

    /** Replaces the name of a DRAFT package, when a package definition gives it a new one. */
    public void rename(String name) {
        if (status != PackageStatus.DRAFT) {
            throw new IllegalStateException("Package " + packageId + " is " + status + "; only a DRAFT can change");
        }
        this.name = name;
    }

    public Long getId() {
        return id;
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
