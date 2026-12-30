package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Key of {@link ProductAttribute}: one value per attribute name per product. */
@Embeddable
public record ProductAttributeId(
        @Column(name = "product_id", length = 64) String productId,
        @Column(name = "name", length = 100) String name) {
}
