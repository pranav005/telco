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
 * A component of a package, for example PO_12_IPHONE_17. Table {@code product}. Named apart from
 * the old {@code com.catalog_service.demo.models.Product} (table {@code products}), which stays
 * until step 8.
 */
@Entity(name = "CatalogProduct")
@Table(name = "product")
public class CatalogProduct extends AssignedIdEntity<String> {

    @Id
    @Column(name = "product_id", length = 64)
    private String productId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", nullable = false, length = 16)
    private CatalogProductType productType;

    /** Always true in this implementation; reserved for a later deactivation feature. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CatalogProduct() {
    }

    /** A new product is active. */
    public CatalogProduct(String productId, String name, CatalogProductType productType) {
        this.productId = productId;
        this.name = name;
        this.productType = productType;
        this.active = true;
    }

    @Override
    public String getId() {
        return productId;
    }

    public String getProductId() {
        return productId;
    }

    public String getName() {
        return name;
    }

    public CatalogProductType getProductType() {
        return productType;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
