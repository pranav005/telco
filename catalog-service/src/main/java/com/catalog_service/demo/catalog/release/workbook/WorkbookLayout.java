package com.catalog_service.demo.catalog.release.workbook;

import java.util.List;

/**
 * The sheets of a release workbook and their column headers, in order (docs/catalog-redesign.md,
 * section 15). The template writes exactly this and the reader accepts exactly this.
 */
public final class WorkbookLayout {

    /** One data sheet: its name and its column headers, in order. */
    public record SheetLayout(String name, List<String> columns) {

        /** The 0-based index of a column of this sheet. */
        int column(String header) {
            int index = columns.indexOf(header);
            if (index < 0) {
                throw new IllegalArgumentException(name + " has no column " + header);
            }
            return index;
        }
    }

    /** Free text for admins; the reader ignores it. */
    public static final String INSTRUCTIONS = "instructions";

    public static final SheetLayout PACKAGES = new SheetLayout("packages",
            List.of("package_id", "version", "name"));
    public static final SheetLayout PRODUCTS = new SheetLayout("products",
            List.of("product_id", "name", "product_type"));
    public static final SheetLayout ATTRIBUTES = new SheetLayout("attributes",
            List.of("product_id", "name", "value"));
    public static final SheetLayout PRICES = new SheetLayout("prices",
            List.of("product_id", "charge_type", "amount", "currency", "installments", "valid_from", "valid_to"));
    public static final SheetLayout BUNDLES = new SheetLayout("bundles",
            List.of("package_id", "bundle_id", "parent_bundle_id", "name", "bundle_type", "required",
                    "min_select", "max_select", "position"));
    public static final SheetLayout BUNDLE_ITEMS = new SheetLayout("bundle_items",
            List.of("package_id", "bundle_id", "product_id", "position", "selection"));

    /** The data sheets, in workbook order. */
    public static final List<SheetLayout> SHEETS = List.of(PACKAGES, PRODUCTS, ATTRIBUTES, PRICES, BUNDLES, BUNDLE_ITEMS);

    private WorkbookLayout() {
    }
}
