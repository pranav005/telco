package com.catalog_service.demo.catalog.admin.definition;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A whole package as one JSON document, {@code schemaVersion} 1 (docs/catalog-redesign.md,
 * section 15): its top-level bundles, nested bundles at any depth, and the products they hold.
 * Field formats are checked here (400); references and rules across the document or against the
 * catalog are checked when it is applied (422, 409). Omitted lists mean none.
 *
 * @param products products the definition creates, or reuses when an identical one already exists;
 *        an item may also refer to an existing catalog product that is not listed here
 * @param bundles the package's top-level bundles, in display order
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PackageDefinition(
        @NotNull Integer schemaVersion,
        @NotBlank @Size(max = 64) String packageId,
        @NotBlank @Size(max = 255) String name,
        List<@NotNull @Valid ProductDefinition> products,
        List<@NotNull @Valid BundleDefinition> bundles) {

    /** The only schema version this server knows. */
    public static final int SCHEMA_VERSION = 1;

    public List<ProductDefinition> productsOrEmpty() {
        return products == null ? List.of() : products;
    }

    public List<BundleDefinition> bundlesOrEmpty() {
        return bundles == null ? List.of() : bundles;
    }
}
