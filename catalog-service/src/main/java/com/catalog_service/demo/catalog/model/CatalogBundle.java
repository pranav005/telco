package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A group of products (and optionally child bundles), for example BND_PAYMENT_OPTIONS. Its place
 * in a package, rules and order live on {@link PackageBundle}. Table {@code bundle}.
 */
@Entity(name = "CatalogBundle")
@Table(name = "bundle")
public class CatalogBundle extends AssignedIdEntity<String> {

    @Id
    @Column(name = "bundle_id", length = 64)
    private String bundleId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "bundle_type", nullable = false, length = 16)
    private BundleType bundleType;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CatalogBundle() {
    }

    public CatalogBundle(String bundleId, String name, BundleType bundleType) {
        this.bundleId = bundleId;
        this.name = name;
        this.bundleType = bundleType;
    }

    @Override
    public String getId() {
        return bundleId;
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

    public Instant getCreatedAt() {
        return createdAt;
    }
}
