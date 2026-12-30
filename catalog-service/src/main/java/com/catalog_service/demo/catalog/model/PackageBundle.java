package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Places a bundle in a package's tree, at any depth, with its selection rules. Table
 * {@code package_bundle}. References are plain business IDs: {@code parentBundleId} is null for a
 * top-level bundle and otherwise names another bundle of the same package.
 */
@Entity
@Table(name = "package_bundle")
public class PackageBundle extends AssignedIdEntity<PackageBundleId> {

    @EmbeddedId
    private PackageBundleId id;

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

    protected PackageBundle() {
    }

    public PackageBundle(String packageId, String bundleId, String parentBundleId, boolean required,
            int minSelect, Integer maxSelect, int displayOrder) {
        this.id = new PackageBundleId(packageId, bundleId);
        this.parentBundleId = parentBundleId;
        this.required = required;
        this.minSelect = minSelect;
        this.maxSelect = maxSelect;
        this.displayOrder = displayOrder;
    }

    @Override
    public PackageBundleId getId() {
        return id;
    }

    public String getPackageId() {
        return id.packageId();
    }

    public String getBundleId() {
        return id.bundleId();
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
}
