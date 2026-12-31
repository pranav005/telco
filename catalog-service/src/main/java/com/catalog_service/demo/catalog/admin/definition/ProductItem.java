package com.catalog_service.demo.catalog.admin.definition;

import com.catalog_service.demo.catalog.model.ProductSelection;
import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A bundle item that places a product, by business ID, with how it is offered in the bundle.
 *
 * @param selection OPTIONAL (offered, not pre-selected), DEFAULT (pre-selected, removable) or
 *        MANDATORY (pre-selected, not removable); omitted means OPTIONAL
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductItem(@NotBlank @Size(max = 64) String productId, ProductSelection selection)
        implements DefinitionItem {

    public ProductSelection selectionOrDefault() {
        return selection == null ? ProductSelection.OPTIONAL : selection;
    }
}
