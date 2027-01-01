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
import jakarta.persistence.UniqueConstraint;

/**
 * One uploaded workbook, for example release 1.3 (docs/catalog-redesign.md, section 6). Every
 * catalog model row except a price names the release that wrote it. Table {@code release}.
 */
@Entity
@Table(name = "release", uniqueConstraints = {
        @UniqueConstraint(name = "uq_release_release_id", columnNames = "release_id"),
        @UniqueConstraint(name = "uq_release_release_number", columnNames = "release_number")})
public class Release {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Business ID, for example 1.3; written from {@code releaseNumber}. */
    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    /** Orders the releases: release IDs don't sort as text. */
    @Column(name = "release_number", nullable = false, updatable = false)
    private int releaseNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReleaseStatus status;

    @Column(name = "file_name", nullable = false, updatable = false)
    private String fileName;

    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "rolled_out_at")
    private Instant rolledOutAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected Release() {
    }

    /** A new release starts as {@link ReleaseStatus#DRAFT}. */
    public Release(String releaseId, int releaseNumber, String fileName, String createdBy) {
        this.releaseId = releaseId;
        this.releaseNumber = releaseNumber;
        this.fileName = fileName;
        this.createdBy = createdBy;
        this.status = ReleaseStatus.DRAFT;
    }

    public Long getId() {
        return id;
    }

    public String getReleaseId() {
        return releaseId;
    }

    public int getReleaseNumber() {
        return releaseNumber;
    }

    public ReleaseStatus getStatus() {
        return status;
    }

    public String getFileName() {
        return fileName;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRolledOutAt() {
        return rolledOutAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }
}
