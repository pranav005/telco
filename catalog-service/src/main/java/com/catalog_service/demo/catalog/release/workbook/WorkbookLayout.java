package com.catalog_service.demo.catalog.release.workbook;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.model.SubscriptionType;
import com.catalog_service.demo.catalog.model.UsageUnit;

/**
 * The sheets of a release workbook and their column headers, in order (docs/catalog-redesign.md,
 * section 15). The template writes exactly this and the reader accepts exactly this.
 */
public final class WorkbookLayout {

    /**
     * One data sheet: its name, its column headers in order, the columns that hold number cells
     * (every other column holds text cells) and the allowed values of its fixed-value columns.
     */
    public record SheetLayout(String name, List<String> columns, Set<String> numberColumns,
            Map<String, List<String>> choices) {

        /** The 0-based index of a column of this sheet. */
        int column(String header) {
            int index = columns.indexOf(header);
            if (index < 0) {
                throw new IllegalArgumentException(name + " has no column " + header);
            }
            return index;
        }
    }

    /** Instructions for admins; the reader ignores it and doesn't require it. */
    public static final String README = "README";

    static final String IN_SALES_YES = "Y";

    public static final SheetLayout OFFERING = new SheetLayout("Offering",
            List.of("package_id", "type", "subtype", "name", "version", "in_sales", "subscription_type"),
            Set.of("version"),
            Map.of("type", List.of("PACKAGE"), "subtype", List.of("DEFAULT"), "in_sales", List.of(IN_SALES_YES, "N"),
                    "subscription_type", names(SubscriptionType.class)));
    public static final SheetLayout BUNDLE_OFFERING = new SheetLayout("Bundle Offering",
            List.of("parent_id", "bundle_id", "type", "subtype", "name", "min_select", "max_select", "sort_order"),
            Set.of("min_select", "max_select", "sort_order"),
            Map.of("type", List.of("BUNDLE"), "subtype", names(BundleType.class)));
    public static final SheetLayout PRODUCT_OFFERING = new SheetLayout("Product Offering",
            List.of("bundle_id", "product_id", "type", "subtype", "name", "selection", "sort_order"),
            Set.of("sort_order"),
            Map.of("type", List.of("PRODUCT"), "subtype", names(CatalogProductType.class),
                    "selection", names(ProductSelection.class)));
    public static final SheetLayout PRODUCT_ATTRIBUTES = new SheetLayout("Product Attributes",
            List.of("product_id", "attribute_name", "attribute_value"), Set.of(), Map.of());
    public static final SheetLayout PRICING = new SheetLayout("Pricing",
            List.of("charge_id", "charge_type", "period", "period_length", "payment_count", "usage_unit", "amount",
                    "currency", "valid_from", "valid_to"),
            Set.of("period_length", "payment_count", "amount"),
            Map.of("charge_type", names(ChargeType.class), "period", names(ChargePeriod.class),
                    "usage_unit", names(UsageUnit.class)));
    public static final SheetLayout PRODUCT_OFFERING_PRICE = new SheetLayout("Product Offering Price",
            List.of("product_id", "charge_id"), Set.of(), Map.of());

    /** The data sheets, in workbook order. */
    public static final List<SheetLayout> SHEETS = List.of(OFFERING, BUNDLE_OFFERING, PRODUCT_OFFERING,
            PRODUCT_ATTRIBUTES, PRICING, PRODUCT_OFFERING_PRICE);

    private WorkbookLayout() {
    }

    private static List<String> names(Class<? extends Enum<?>> type) {
        return Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
    }
}
