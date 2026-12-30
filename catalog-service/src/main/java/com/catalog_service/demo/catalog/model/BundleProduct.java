package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Places a product in one bundle of a package. Table {@code bundle_product}. */
@Entity
@Table(name = "bundle_product")
public class BundleProduct extends AssignedIdEntity<BundleProductId> {

    @EmbeddedId
    private BundleProductId id;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    protected BundleProduct() {
    }

    public BundleProduct(String packageId, String bundleId, String productId, int displayOrder) {
        this.id = new BundleProductId(packageId, bundleId, productId);
        this.displayOrder = displayOrder;
    }

    @Override
    public BundleProductId getId() {
        return id;
    }

    public String getPackageId() {
        return id.packageId();
    }

    public String getBundleId() {
        return id.bundleId();
    }

    public String getProductId() {
        return id.productId();
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}
