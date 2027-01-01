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
 * A component of a package, for example PO_12_IPHONE_17. Table {@code product}. Named apart from
 * the old {@code com.catalog_service.demo.models.Product} (table {@code products}), which stays
 * until step 11.
 */
@Entity(name = "CatalogProduct")
@Table(name = "product",
        uniqueConstraints = @UniqueConstraint(name = "uq_product_product_id", columnNames = "product_id"))
public class CatalogProduct {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Business ID, unique and permanent; references from other tables use it. */
    @Column(name = "product_id", nullable = false, updatable = false, length = 64)
    private String productId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", nullable = false, length = 16)
    private CatalogProductType productType;

    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CatalogProduct() {
    }

    public CatalogProduct(String productId, String name, CatalogProductType productType, String releaseId) {
        this.productId = productId;
        this.name = name;
        this.productType = productType;
        this.releaseId = releaseId;
    }

    public Long getId() {
        return id;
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
