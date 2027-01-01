package com.catalog_service.demo.catalog.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Places a bundle in a package version's tree, at any depth, with its selection rules. Table
 * {@code package_bundle}. References are plain business IDs: {@code parentBundleId} is null for a
 * top-level bundle and otherwise names another bundle of the same package version.
 */
@Entity
@Table(name = "package_bundle", uniqueConstraints = @UniqueConstraint(name = "uq_package_bundle",
        columnNames = {"package_id", "release_id", "bundle_id"}))
public class PackageBundle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "package_id", nullable = false, length = 64)
    private String packageId;

    /** With {@code packageId}: the package version this row belongs to. */
    @Column(name = "release_id", nullable = false, updatable = false, length = 16)
    private String releaseId;

    @Column(name = "bundle_id", nullable = false, length = 64)
    private String bundleId;

    @Column(name = "parent_bundle_id", length = 64)
    private String parentBundleId;

    @Column(name = "required", nullable = false)
    private boolean required;

    @Column(name = "min_select", nullable = false)
    private int minSelect;

    /** Null means no upper limit. */
    @Column(name = "max_select")
    private Integer maxSelect;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    protected PackageBundle() {
    }

    public PackageBundle(String packageId, String releaseId, String bundleId, String parentBundleId,
            boolean required, int minSelect, Integer maxSelect, int displayOrder) {
        this.packageId = packageId;
        this.releaseId = releaseId;
        this.bundleId = bundleId;
        this.parentBundleId = parentBundleId;
        this.required = required;
        this.minSelect = minSelect;
        this.maxSelect = maxSelect;
        this.displayOrder = displayOrder;
    }

    public Long getId() {
        return id;
    }

    public String getPackageId() {
        return packageId;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getParentBundleId() {
        return parentBundleId;
    }

    public boolean isRequired() {
        return required;
    }

    public int getMinSelect() {
        return minSelect;
    }

    public Integer getMaxSelect() {
        return maxSelect;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }

    public String getReleaseId() {
        return releaseId;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }
}
