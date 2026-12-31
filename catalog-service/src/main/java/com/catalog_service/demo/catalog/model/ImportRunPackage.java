package com.catalog_service.demo.catalog.model;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * One package of an applied upload, with what applying it did and the SHA-256 of its canonical
 * definition (docs/catalog-redesign.md, section 15). Table {@code import_run_package}.
 */
@Entity
@Table(name = "import_run_package",
        uniqueConstraints = @UniqueConstraint(name = "uq_import_run_package",
                columnNames = {"import_run_id", "package_id"}))
public class ImportRunPackage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "import_run_id", nullable = false, updatable = false)
    private Long importRunId;

    @Column(name = "package_id", nullable = false, length = 64, updatable = false)
    private String packageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 16, updatable = false)
    private DefinitionOutcome outcome;

    /** Lower-case hex SHA-256, 64 characters. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "definition_hash", nullable = false, length = 64, updatable = false)
    private String definitionHash;

    protected ImportRunPackage() {
    }

    public ImportRunPackage(Long importRunId, String packageId, DefinitionOutcome outcome, String definitionHash) {
        this.importRunId = importRunId;
        this.packageId = packageId;
        this.outcome = outcome;
        this.definitionHash = definitionHash;
    }

    public Long getId() {
        return id;
    }

    public Long getImportRunId() {
        return importRunId;
    }

    public String getPackageId() {
        return packageId;
    }

    public DefinitionOutcome getOutcome() {
        return outcome;
    }

    public String getDefinitionHash() {
        return definitionHash;
    }
}
