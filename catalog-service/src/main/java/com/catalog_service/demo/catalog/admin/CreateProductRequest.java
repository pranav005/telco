package com.catalog_service.demo.catalog.admin;

import java.util.List;

import com.catalog_service.demo.catalog.model.CatalogProductType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /admin/products}. Attributes are a list rather than a JSON object so a
 * repeated name is reported instead of silently keeping one of the values; omitted means none.
 */
public record CreateProductRequest(
        @NotBlank @Size(max = 64) String productId,
        @NotBlank @Size(max = 255) String name,
        @NotNull CatalogProductType productType,
        List<@NotNull @Valid AttributeEntry> attributes) {

    public List<AttributeEntry> attributesOrEmpty() {
        return attributes == null ? List.of() : attributes;
    }
}
