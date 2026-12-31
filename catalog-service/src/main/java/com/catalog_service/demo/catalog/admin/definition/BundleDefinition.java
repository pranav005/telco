package com.catalog_service.demo.catalog.admin.definition;

import java.util.List;

import com.catalog_service.demo.catalog.model.BundleType;
import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * A bundle of a package definition with its selection rules and items. An item's position in
 * {@code items} is its display order, shared by products and nested bundles (rules S3 and S10).
 *
 * @param maxSelect null means no upper limit
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BundleDefinition(
        @NotBlank @Size(max = 64) String bundleId,
        @NotBlank @Size(max = 255) String name,
        @NotNull BundleType type,
        @NotNull Boolean required,
        @NotNull @PositiveOrZero Integer minSelect,
        @PositiveOrZero Integer maxSelect,
        @JsonDeserialize(contentUsing = DefinitionItemDeserializer.class)
        List<@NotNull @Valid DefinitionItem> items) implements DefinitionItem {

    public List<DefinitionItem> itemsOrEmpty() {
        return items == null ? List.of() : items;
    }
}
