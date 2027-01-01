package com.catalog_service.demo.catalog.model;

/**
 * Kind of catalog product (a package component). Matches chk_product_type. Named apart from the
 * old {@code com.catalog_service.demo.models.ProductType}, which stays until step 11.
 */
public enum CatalogProductType {
    SPECIFICATION,
    PAYMENT,
    SERVICE
}
