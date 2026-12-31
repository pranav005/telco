package com.catalog_service.demo.catalog.admin.definition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.AdminExceptionHandler;
import com.catalog_service.demo.catalog.admin.Violation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.Validator;

/** Admin API for package definitions (docs/catalog-redesign.md, sections 8 and 15). */
@RestController
@RequestMapping("/admin/package-definitions")
public class PackageDefinitionController {

    static final String UNSUPPORTED_SCHEMA_VERSION = "UNSUPPORTED_SCHEMA_VERSION";
    static final String PACKAGE_ID_MISMATCH = "PACKAGE_ID_MISMATCH";

    private final PackageDefinitionService service;
    private final Validator validator;

    public PackageDefinitionController(PackageDefinitionService service, Validator validator) {
        this.service = service;
        this.validator = validator;
    }

    /**
     * Creates or replaces a DRAFT package from {@code definition}; with {@code dryRun} only
     * validates it and reports what applying it would do. 400 takes precedence over every other
     * error, because nothing else can be checked reliably in malformed input.
     */
    @PutMapping("/{packageId}")
    public DefinitionReport apply(@PathVariable String packageId,
            @RequestParam(defaultValue = "false") boolean dryRun, @RequestBody PackageDefinition definition) {
        List<Violation> malformed = malformed(packageId, definition);
        if (!malformed.isEmpty()) {
            throw AdminApiException.badRequest(malformed);
        }
        return service.apply(definition, dryRun);
    }

    @GetMapping("/{packageId}")
    public PackageDefinition export(@PathVariable String packageId) {
        return service.export(packageId);
    }

    /**
     * Every 400 of the definition: an unknown {@code schemaVersion} alone (the rest of the
     * document cannot be read as version 1), otherwise every invalid field and a body
     * {@code packageId} that differs from the path.
     */
    private List<Violation> malformed(String packageId, PackageDefinition definition) {
        if (definition.schemaVersion() != null && definition.schemaVersion() != PackageDefinition.SCHEMA_VERSION) {
            return List.of(new Violation(UNSUPPORTED_SCHEMA_VERSION, "schemaVersion", "schemaVersion "
                    + definition.schemaVersion() + " is not supported; this server reads schemaVersion "
                    + PackageDefinition.SCHEMA_VERSION));
        }
        List<Violation> violations = new ArrayList<>();
        validator.validate(definition).stream()
                .map(violation -> new Violation(AdminExceptionHandler.INVALID_FIELD, path(violation),
                        violation.getMessage()))
                .sorted(Comparator.comparing(Violation::field).thenComparing(Violation::message))
                .forEach(violations::add);
        if (definition.packageId() != null && !Objects.equals(definition.packageId(), packageId)) {
            violations.add(new Violation(PACKAGE_ID_MISMATCH, "packageId", "packageId " + definition.packageId()
                    + " differs from " + packageId + " in the path"));
        }
        return violations;
    }

    /** The JSON path of a violated field, for example {@code bundles[1].items[0].productId}. */
    private static String path(ConstraintViolation<?> violation) {
        StringBuilder path = new StringBuilder();
        for (Path.Node node : violation.getPropertyPath()) {
            if (node.isInIterable()) {
                path.append('[').append(node.getIndex() != null ? node.getIndex() : node.getKey()).append(']');
            }
            if (node.getKind() == ElementKind.PROPERTY) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(node.getName());
            }
        }
        return path.toString();
    }
}
