package com.catalog_service.demo.catalog.admin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rejects request bodies of the admin API that contain a field the request does not have, at any
 * depth, with 400 {@code UNKNOWN_FIELD} listing every such field with its JSON path. The rest of the
 * application keeps the default of ignoring unknown fields, so only controllers in this package are
 * affected. A field is unknown when it is not part of the request type it appears in, for example
 * {@code kind} in a price, which the API infers.
 *
 * <p>Unknown fields are found by reading the body once with a copy of the application's mapper that
 * records them, before the normal read; they are reported on their own, before any other field
 * check. A body that cannot be read is left to the normal read and its 400, even when unknown
 * fields were seen before the failure.
 */
@ControllerAdvice(basePackageClasses = AdminExceptionHandler.class)
public class RejectUnknownFieldsAdvice extends RequestBodyAdviceAdapter {

    public static final String UNKNOWN_FIELD = "UNKNOWN_FIELD";

    /**
     * Context attribute holding the JSON path of the value a nested read starts at, for a
     * deserializer that reads part of the body as a tree (whose own paths start at that value).
     */
    public static final Object PATH_PREFIX = RejectUnknownFieldsAdvice.class.getName() + ".pathPrefix";
    private static final Object FOUND = RejectUnknownFieldsAdvice.class.getName() + ".found";

    private final JsonMapper recordingMapper;

    public RejectUnknownFieldsAdvice(JsonMapper mapper) {
        this.recordingMapper = mapper.rebuild().addHandler(new RecordUnknownFields()).build();
    }

    @Override
    public boolean supports(MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input, MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        byte[] body = input.getBody().readAllBytes();
        List<String> unknown = new ArrayList<>();
        try {
            recordingMapper.readerFor(recordingMapper.constructType(targetType))
                    .withAttribute(FOUND, unknown)
                    .readValue(body);
        } catch (JacksonException unreadable) {
            // The normal read reports it.
            unknown.clear();
        }
        if (!unknown.isEmpty()) {
            throw AdminApiException.badRequest(unknown.stream()
                    .map(field -> new Violation(UNKNOWN_FIELD, field, "is not a field of this request"))
                    .toList());
        }
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(body);
            }

            @Override
            public HttpHeaders getHeaders() {
                return input.getHeaders();
            }
        };
    }

    /**
     * The JSON path of the parser's current position, for example {@code bundles[1].items[0]},
     * prefixed with {@link #PATH_PREFIX} when the parser reads a part of the body.
     */
    public static String currentPath(JsonParser parser, DeserializationContext context) {
        StringBuilder path = new StringBuilder();
        Object prefix = context.getAttribute(PATH_PREFIX);
        if (prefix != null) {
            path.append(prefix);
        }
        for (JsonPointer pointer = parser.streamReadContext().pathAsPointer(); !pointer.matches();
                pointer = pointer.tail()) {
            if (pointer.mayMatchElement()) {
                path.append('[').append(pointer.getMatchingIndex()).append(']');
            } else {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(pointer.getMatchingProperty());
            }
        }
        return path.toString();
    }

    private static final class RecordUnknownFields extends DeserializationProblemHandler {

        @Override
        @SuppressWarnings("unchecked")
        public boolean handleUnknownProperty(DeserializationContext context, JsonParser parser,
                ValueDeserializer<?> deserializer, Object beanOrClass, String propertyName) {
            List<String> found = (List<String>) context.getAttribute(FOUND);
            if (found == null) {
                return false;
            }
            found.add(currentPath(parser, context));
            parser.skipChildren();
            return true;
        }
    }
}
