package com.catalog_service.demo.catalog.admin.definition;

import java.util.LinkedHashMap;
import java.util.Map;

import com.catalog_service.demo.catalog.admin.InvalidValueException;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a JSON object of string values, rejecting a name that appears twice. JSON parsers
 * normally keep the last of two equal names without a word, which would drop an attribute value
 * the admin typed. Values must be JSON strings (or null, which validation then rejects).
 */
public class UniqueKeyStringMapDeserializer extends ValueDeserializer<Map<String, String>> {

    @Override
    public Map<String, String> deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.isExpectedStartObjectToken()) {
            throw new InvalidValueException(parser, "must be a JSON object of names to text values");
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (String name = parser.nextName(); name != null; name = parser.nextName()) {
            JsonToken token = parser.nextToken();
            String value;
            if (token == JsonToken.VALUE_STRING) {
                value = parser.getString();
            } else if (token == JsonToken.VALUE_NULL) {
                value = null;
            } else {
                throw new InvalidValueException(parser, "the value of " + name + " must be text");
            }
            if (values.containsKey(name)) {
                throw new InvalidValueException(parser, name + " appears more than once");
            }
            values.put(name, value);
        }
        return values;
    }
}
