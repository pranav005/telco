package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One applied (non-dry-run) upload of package definitions, a JSON definition or an Excel workbook
 * (docs/catalog-redesign.md, section 15). Table {@code import_run}. The numeric id is internal.
 */
@Entity
@Table(name = "import_run")
public class ImportRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16, updatable = false)
    private ImportChannel channel;

    /** The workbook's file name; null for JSON. */
    @Column(name = "source_name", updatable = false)
    private String sourceName;

    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportRun() {
    }

    public ImportRun(ImportChannel channel, String sourceName, String createdBy) {
        this.channel = channel;
        this.sourceName = sourceName;
        this.createdBy = createdBy;
    }

    public Long getId() {
        return id;
    }

    public ImportChannel getChannel() {
        return channel;
    }

    public String getSourceName() {
        return sourceName;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
