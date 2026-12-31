package com.catalog_service.demo.catalog.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A product attribute (RAM = 8 GB), in requests and responses. Sizes match product_attribute. */
public record AttributeEntry(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 1000) String value) {
}
