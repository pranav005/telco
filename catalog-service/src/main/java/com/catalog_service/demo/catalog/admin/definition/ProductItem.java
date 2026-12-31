package com.catalog_service.demo.catalog.admin.definition;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A bundle item that places a product, by business ID. */
public record ProductItem(@NotBlank @Size(max = 64) String productId) implements DefinitionItem {
}
