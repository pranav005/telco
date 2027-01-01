package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** A name/value detail of a product, for example RAM = 8 GB. Table {@code product_attribute}. */
@Entity
@Table(name = "product_attribute",
        uniqueConstraints = @UniqueConstraint(name = "uq_product_attribute", columnNames = {"product_id", "name"}))
public class ProductAttribute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "product_id", nullable = false, length = 64)
    private String productId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "value", nullable = false, length = 1000)
    private String value;

    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    protected ProductAttribute() {
    }

    public ProductAttribute(String productId, String name, String value, String releaseId) {
        this.productId = productId;
        this.name = name;
        this.value = value;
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

    public String getValue() {
        return value;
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
}
