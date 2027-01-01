package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A group of products (and optionally child bundles), for example BND_PAYMENT_OPTIONS. Its place
 * in a package, rules and order live on {@link PackageBundle}. Table {@code bundle}.
 */
@Entity(name = "CatalogBundle")
@Table(name = "bundle",
        uniqueConstraints = @UniqueConstraint(name = "uq_bundle_bundle_id", columnNames = "bundle_id"))
public class CatalogBundle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Business ID, unique and permanent; references from other tables use it. */
    @Column(name = "bundle_id", nullable = false, updatable = false, length = 64)
    private String bundleId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "bundle_type", nullable = false, length = 16)
    private BundleType bundleType;

    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CatalogBundle() {
    }

    public CatalogBundle(String bundleId, String name, BundleType bundleType, String releaseId) {
        this.bundleId = bundleId;
        this.name = name;
        this.bundleType = bundleType;
        this.releaseId = releaseId;
    }

    public Long getId() {
        return id;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getName() {
        return name;
    }

    public BundleType getBundleType() {
        return bundleType;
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
