package com.catalog_service.demo.catalog.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Places a product in one bundle of a package. Table {@code bundle_product}. */
@Entity
@Table(name = "bundle_product",
        uniqueConstraints = @UniqueConstraint(name = "uq_bundle_product",
                columnNames = {"package_id", "bundle_id", "product_id"}))
public class BundleProduct {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "package_id", nullable = false, length = 64)
    private String packageId;

    @Column(name = "bundle_id", nullable = false, length = 64)
    private String bundleId;

    @Column(name = "product_id", nullable = false, length = 64)
    private String productId;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    protected BundleProduct() {
    }

    public BundleProduct(String packageId, String bundleId, String productId, int displayOrder) {
        this.packageId = packageId;
        this.bundleId = bundleId;
        this.productId = productId;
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

    public String getProductId() {
        return productId;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}
