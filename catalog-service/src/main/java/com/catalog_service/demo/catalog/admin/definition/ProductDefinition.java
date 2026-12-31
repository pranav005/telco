package com.catalog_service.demo.catalog.admin.definition;

import java.util.List;
import java.util.Map;

import com.catalog_service.demo.catalog.admin.AddPriceRequest;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * A product of a package definition, with its attributes and price entries. A price entry has
 * exactly the fields of {@code POST /admin/products/{productId}/prices}: one with {@code validTo}
 * is a sale, one without a regular price (section 15).
 *
 * @param attributes name to value; a name given twice is rejected rather than silently keeping one
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductDefinition(
        @NotBlank @Size(max = 64) String productId,
        @NotBlank @Size(max = 255) String name,
        @NotNull CatalogProductType productType,
        @JsonDeserialize(using = UniqueKeyStringMapDeserializer.class)
        Map<@NotBlank @Size(max = 100) String, @NotBlank @Size(max = 1000) String> attributes,
        List<@NotNull @Valid AddPriceRequest> prices) {

    public Map<String, String> attributesOrEmpty() {
        return attributes == null ? Map.of() : attributes;
    }

    public List<AddPriceRequest> pricesOrEmpty() {
        return prices == null ? List.of() : prices;
    }
}
