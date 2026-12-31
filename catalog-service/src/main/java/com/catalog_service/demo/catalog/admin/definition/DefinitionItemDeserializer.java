package com.catalog_service.demo.catalog.admin.definition;

import com.catalog_service.demo.catalog.admin.InvalidValueException;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a bundle item: an object with a {@code productId} is a product, one with a
 * {@code bundleId} a nested bundle. An item with both, or with neither, is rejected, rather than
 * guessing which one the admin meant.
 */
public class DefinitionItemDeserializer extends ValueDeserializer<DefinitionItem> {

    @Override
    public DefinitionItem deserialize(JsonParser parser, DeserializationContext context) {
        JsonNode node = context.readTree(parser);
        if (node == null || !node.isObject()) {
            throw new InvalidValueException(parser, "must be a product item or a bundle object");
        }
        boolean product = node.has("productId");
        boolean bundle = node.has("bundleId");
        if (product == bundle) {
            throw new InvalidValueException(parser, "an item has either a productId (a product) or a bundleId"
                    + " (a nested bundle), " + (product ? "not both" : "but has neither"));
        }
        if (product) {
            return context.readTreeAsValue(node, ProductItem.class);
        }
        return context.readTreeAsValue(node, BundleDefinition.class);
    }
}
