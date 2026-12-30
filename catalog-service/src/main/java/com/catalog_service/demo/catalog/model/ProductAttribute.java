package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A name/value detail of a product, for example RAM = 8 GB. Table {@code product_attribute}. */
@Entity
@Table(name = "product_attribute")
public class ProductAttribute extends AssignedIdEntity<ProductAttributeId> {

    @EmbeddedId
    private ProductAttributeId id;

    @Column(name = "value", nullable = false, length = 1000)
    private String value;

    protected ProductAttribute() {
    }

    public ProductAttribute(String productId, String name, String value) {
        this.id = new ProductAttributeId(productId, name);
        this.value = value;
    }

    @Override
    public ProductAttributeId getId() {
        return id;
    }

    public String getProductId() {
        return id.productId();
    }

    public String getName() {
        return id.name();
    }

    public String getValue() {
        return value;
    }
}
