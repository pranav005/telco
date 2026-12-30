package com.catalog_service.demo.catalog.model;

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

    protected ProductAttribute() {
    }

    public ProductAttribute(String productId, String name, String value) {
        this.productId = productId;
        this.name = name;
        this.value = value;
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
}
