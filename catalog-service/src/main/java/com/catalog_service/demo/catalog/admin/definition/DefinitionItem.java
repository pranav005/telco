package com.catalog_service.demo.catalog.admin.definition;

/**
 * An entry of a bundle's {@code items}: a product ({@code {"productId": ...}}) or a nested bundle
 * (a full bundle object with a {@code bundleId}). The JSON carries no type tag; see
 * {@link DefinitionItemDeserializer} for how the kind is told.
 */
public sealed interface DefinitionItem permits ProductItem, BundleDefinition {
}
