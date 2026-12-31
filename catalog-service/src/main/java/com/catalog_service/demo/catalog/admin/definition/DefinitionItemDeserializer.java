package com.catalog_service.demo.catalog.admin.definition;

import com.catalog_service.demo.catalog.admin.InvalidValueException;
import com.catalog_service.demo.catalog.admin.RejectUnknownFieldsAdvice;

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
        // Paths of a nested read start at this item, so the unknown-field check is told where it is.
        Object outerPrefix = context.getAttribute(RejectUnknownFieldsAdvice.PATH_PREFIX);
        String itemPath = RejectUnknownFieldsAdvice.currentPath(parser, context);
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
        context.setAttribute(RejectUnknownFieldsAdvice.PATH_PREFIX, itemPath);
        try {
            if (product) {
                return context.readTreeAsValue(node, ProductItem.class);
            }
            return context.readTreeAsValue(node, BundleDefinition.class);
        } finally {
            context.setAttribute(RejectUnknownFieldsAdvice.PATH_PREFIX, outerPrefix);
        }
    }
}
