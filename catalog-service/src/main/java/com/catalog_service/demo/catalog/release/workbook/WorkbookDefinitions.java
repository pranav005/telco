package com.catalog_service.demo.catalog.release.workbook;

import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.BUNDLE_OFFERING;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.OFFERING;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.PRODUCT_ATTRIBUTES;
import static com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.PRODUCT_OFFERING;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.release.definition.BundleDefinition;
import com.catalog_service.demo.catalog.release.definition.BundleNode;
import com.catalog_service.demo.catalog.release.definition.PackageDefinition;
import com.catalog_service.demo.catalog.release.definition.ProductDefinition;
import com.catalog_service.demo.catalog.release.definition.ProductDefinition.Attribute;
import com.catalog_service.demo.catalog.release.definition.ProductNode;
import com.catalog_service.demo.catalog.release.definition.ReleaseDefinition;
import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * Turns the rows of a release workbook into a {@link ReleaseDefinition} and finds the 422 errors of
 * the workbook's own rules: how its rows refer to each other (docs/catalog-redesign.md, section 15,
 * "How rows become package versions"). It doesn't throw, because the caller lists these violations
 * together with database conflicts and the publish rules, which run on the definition. The release
 * is best effort: a row with an error is left out and the rest is built.
 *
 * <p>Each violation's {@code field} is a cell ({@code 'Bundle Offering'!A7}) or a whole row
 * ({@code 'Bundle Offering'!7:7}); each node's {@code source} is its row. Violations are listed
 * rule by rule, in the order of the rules below and then those of {@link WorkbookCharges}, and row
 * by row within a rule.
 */
public final class WorkbookDefinitions {

    static final String DUPLICATE_PACKAGE = "DUPLICATE_PACKAGE";
    static final String UNKNOWN_PARENT = "UNKNOWN_PARENT";
    static final String AMBIGUOUS_PARENT = "AMBIGUOUS_PARENT";
    static final String UNKNOWN_BUNDLE = "UNKNOWN_BUNDLE";
    static final String CYCLE = "S8";
    static final String DUPLICATE_BUNDLE = "DUPLICATE_BUNDLE";
    static final String DUPLICATE_PRODUCT = "DUPLICATE_PRODUCT";
    static final String UNREFERENCED_BUNDLE = "UNREFERENCED_BUNDLE";
    static final String UNREFERENCED_PRODUCT = "UNREFERENCED_PRODUCT";
    static final String INCONSISTENT_BUNDLE = "INCONSISTENT_BUNDLE";
    static final String INCONSISTENT_PRODUCT = "INCONSISTENT_PRODUCT";
    static final String UNKNOWN_PRODUCT = "UNKNOWN_PRODUCT";
    static final String DUPLICATE_ATTRIBUTE = "DUPLICATE_ATTRIBUTE";

    /** The release built from the rows that have no error, and every violation found. */
    public record Result(ReleaseDefinition release, List<Violation> violations) {

        public Result {
            violations = List.copyOf(violations);
        }
    }

    private final WorkbookRows rows;
    private final Instant now;
    private final List<Violation> violations = new ArrayList<>();
    /** The first row of each bundle and product, which gives its name and type. */
    private final Map<String, BundleOfferingRow> firstBundleRows = new HashMap<>();
    private final Map<String, ProductOfferingRow> firstProductRows = new HashMap<>();
    /** The tree's edges, in sheet row order: rows by the package, or the bundle, they are placed in. */
    private final Map<String, List<BundleOfferingRow>> topLevelBundles = new HashMap<>();
    private final Map<String, List<BundleOfferingRow>> childBundles = new HashMap<>();
    private final Map<String, List<ProductOfferingRow>> bundleProducts = new HashMap<>();
    /** Row numbers of rows with an error that keeps them out of every tree. */
    private final Set<Integer> unknownParentRows = new HashSet<>();
    private final Set<Integer> unknownBundleRows = new HashSet<>();
    /** Row numbers of the Bundle Offering rows some package's walk reached. */
    private final Set<Integer> reachedBundleRows = new HashSet<>();
    /** The bundles and products placed in at least one package, in business-ID order. */
    private final Set<String> placedBundles = new TreeSet<>();
    private final Set<String> placedProducts = new TreeSet<>();
    /** The products whose Product Offering rows are all under bundles that are in no package. */
    private final Set<String> unreferencedProducts = new HashSet<>();
    private final Map<String, List<Attribute>> attributes = new HashMap<>();

    private WorkbookDefinitions(WorkbookRows rows, Instant now) {
        this.rows = rows;
        this.now = now;
        rows.bundleOfferings().forEach(row -> firstBundleRows.putIfAbsent(row.bundleId(), row));
        rows.productOfferings().forEach(row -> firstProductRows.putIfAbsent(row.productId(), row));
    }

    /**
     * {@code now} is the upload time, in whole microseconds: a price version may not start before it,
     * and one without {@code valid_from} starts at it.
     */
    public static Result build(WorkbookRows rows, Instant now) {
        return new WorkbookDefinitions(rows, now).result();
    }

    private Result result() {
        List<OfferingRow> packageRows = packages();
        linkBundles();
        linkProducts();
        List<PackageDefinition> packages = packageRows.stream().map(row -> new Walk(row).build()).toList();
        unreferenced();
        consistency();
        attributes();
        WorkbookCharges charges = new WorkbookCharges(rows, now, placedProducts, firstProductRows,
                unreferencedProducts, violations);
        charges.check();
        return new Result(new ReleaseDefinition(packages, bundles(), products(charges), charges.charges()), violations);
    }

    /** Rule 1: each Offering row is a package version; a package is in one row. */
    private List<OfferingRow> packages() {
        Map<String, OfferingRow> packages = new LinkedHashMap<>();
        for (OfferingRow row : rows.offerings()) {
            OfferingRow first = packages.putIfAbsent(row.packageId(), row);
            if (first != null) {
                violation(DUPLICATE_PACKAGE, cell(OFFERING, row.row(), "package_id"),
                        "package " + row.packageId() + " is already on row " + first.row());
            }
        }
        return List.copyOf(packages.values());
    }

    /** Rule 2: a parent_id names a package or a bundle, not both and not neither. */
    private void linkBundles() {
        Set<String> packageIds = rows.offerings().stream().map(OfferingRow::packageId).collect(Collectors.toSet());
        for (BundleOfferingRow row : rows.bundleOfferings()) {
            boolean isPackage = packageIds.contains(row.parentId());
            boolean isBundle = firstBundleRows.containsKey(row.parentId());
            if (isPackage && isBundle) {
                unknownParentRows.add(row.row());
                violation(AMBIGUOUS_PARENT, cell(BUNDLE_OFFERING, row.row(), "parent_id"),
                        row.parentId() + " is both a package in Offering and a bundle in Bundle Offering");
            } else if (isPackage) {
                topLevelBundles.computeIfAbsent(row.parentId(), id -> new ArrayList<>()).add(row);
            } else if (isBundle) {
                childBundles.computeIfAbsent(row.parentId(), id -> new ArrayList<>()).add(row);
            } else {
                unknownParentRows.add(row.row());
                violation(UNKNOWN_PARENT, cell(BUNDLE_OFFERING, row.row(), "parent_id"),
                        row.parentId() + " is neither a package in Offering nor a bundle in Bundle Offering");
            }
        }
    }

    /** Rule 3: a product is placed in a bundle of Bundle Offering. */
    private void linkProducts() {
        for (ProductOfferingRow row : rows.productOfferings()) {
            if (firstBundleRows.containsKey(row.bundleId())) {
                bundleProducts.computeIfAbsent(row.bundleId(), id -> new ArrayList<>()).add(row);
            } else {
                unknownBundleRows.add(row.row());
                violation(UNKNOWN_BUNDLE, cell(PRODUCT_OFFERING, row.row(), "bundle_id"),
                        "bundle " + row.bundleId() + " is in no Bundle Offering row");
            }
        }
    }

    /**
     * Rule 4: one package's tree, walked depth first from its top-level bundles. A bundle's rows are
     * shared by every package that uses it, so one row can have an error in each of them.
     */
    private final class Walk {

        private final OfferingRow offering;
        /** The bundles from the top-level bundle down to the current one. */
        private final List<String> path = new ArrayList<>();
        private final Set<String> bundles = new HashSet<>();
        private final Set<String> products = new HashSet<>();

        Walk(OfferingRow offering) {
            this.offering = offering;
        }

        PackageDefinition build() {
            return new PackageDefinition(offering.packageId(), offering.version(), offering.name(),
                    offering.inSales(), offering.subscriptionType(),
                    place(topLevelBundles.getOrDefault(offering.packageId(), List.of())),
                    wholeRow(OFFERING, offering.row()));
        }

        private List<BundleNode> place(List<BundleOfferingRow> bundleRows) {
            List<BundleNode> nodes = new ArrayList<>();
            for (BundleOfferingRow row : bundleRows) {
                reachedBundleRows.add(row.row());
                String source = wholeRow(BUNDLE_OFFERING, row.row());
                if (path.contains(row.bundleId())) {
                    List<String> cycle = new ArrayList<>(path.subList(path.indexOf(row.bundleId()), path.size()));
                    cycle.add(row.bundleId());
                    violation(CYCLE, source, "bundles form a cycle in package " + offering.packageId() + ": "
                            + String.join(" > ", cycle));
                } else if (!bundles.add(row.bundleId())) {
                    violation(DUPLICATE_BUNDLE, source,
                            "bundle " + row.bundleId() + " is already in package " + offering.packageId());
                } else {
                    nodes.add(node(row, source));
                }
            }
            return nodes;
        }

        private BundleNode node(BundleOfferingRow row, String source) {
            placedBundles.add(row.bundleId());
            List<ProductNode> productNodes = new ArrayList<>();
            for (ProductOfferingRow product : bundleProducts.getOrDefault(row.bundleId(), List.of())) {
                if (products.add(product.productId())) {
                    placedProducts.add(product.productId());
                    productNodes.add(new ProductNode(product.productId(), product.selection(), product.sortOrder(),
                            wholeRow(PRODUCT_OFFERING, product.row())));
                } else {
                    violation(DUPLICATE_PRODUCT, cell(PRODUCT_OFFERING, product.row(), "product_id"),
                            "product " + product.productId() + " is already in package " + offering.packageId());
                }
            }
            path.add(row.bundleId());
            List<BundleNode> children = place(childBundles.getOrDefault(row.bundleId(), List.of()));
            path.removeLast();
            return new BundleNode(row.bundleId(), row.minSelect(), row.maxSelect(), row.sortOrder(), children,
                    productNodes, source);
        }
    }

    /** Rule 5: every row belongs to at least one package version. */
    private void unreferenced() {
        for (BundleOfferingRow row : rows.bundleOfferings()) {
            if (!reachedBundleRows.contains(row.row()) && !unknownParentRows.contains(row.row())) {
                violation(UNREFERENCED_BUNDLE, wholeRow(BUNDLE_OFFERING, row.row()), "bundle " + row.bundleId()
                        + " is in no package: its parents never lead to a package in Offering");
            }
        }
        for (ProductOfferingRow row : rows.productOfferings()) {
            if (!placedProducts.contains(row.productId()) && !unknownBundleRows.contains(row.row())) {
                unreferencedProducts.add(row.productId());
                violations.add(unreferencedProduct(wholeRow(PRODUCT_OFFERING, row.row()), row.productId()));
            }
        }
        for (ProductAttributeRow row : rows.productAttributes()) {
            if (unreferencedProducts.contains(row.productId())) {
                violations.add(unreferencedProduct(wholeRow(PRODUCT_ATTRIBUTES, row.row()), row.productId()));
            }
        }
        // WorkbookCharges reports the Product Offering Price rows of these products with the same code.
    }

    static Violation unreferencedProduct(String field, String productId) {
        return new Violation(UNREFERENCED_PRODUCT, field,
                "product " + productId + " is in no package: none of its bundles is in one");
    }

    /** Rule 6: every row of a bundle or product has its first row's name and subtype. */
    private void consistency() {
        for (BundleOfferingRow row : rows.bundleOfferings()) {
            BundleOfferingRow first = firstBundleRows.get(row.bundleId());
            consistent(INCONSISTENT_BUNDLE, BUNDLE_OFFERING, row.row(), "bundle " + row.bundleId(), first.row(),
                    first.name(), row.name(), first.bundleType(), row.bundleType());
        }
        for (ProductOfferingRow row : rows.productOfferings()) {
            ProductOfferingRow first = firstProductRows.get(row.productId());
            consistent(INCONSISTENT_PRODUCT, PRODUCT_OFFERING, row.row(), "product " + row.productId(), first.row(),
                    first.name(), row.name(), first.productType(), row.productType());
        }
    }

    private void consistent(String rule, SheetLayout sheet, int row, String item, int firstRow, String firstName,
            String name, Enum<?> firstType, Enum<?> type) {
        // subtype is left of name on both sheets, so a row's errors read left to right.
        if (type != firstType) {
            violation(rule, cell(sheet, row, "subtype"),
                    item + " has subtype " + firstType + " on row " + firstRow + ", not " + type);
        }
        if (!name.equals(firstName)) {
            violation(rule, cell(sheet, row, "name"),
                    item + " is named \"" + firstName + "\" on row " + firstRow + ", not \"" + name + "\"");
        }
    }

    /** Rule 7: attributes belong to a product of Product Offering, each name once per product. */
    private void attributes() {
        for (ProductAttributeRow row : rows.productAttributes()) {
            if (!firstProductRows.containsKey(row.productId())) {
                violation(UNKNOWN_PRODUCT, cell(PRODUCT_ATTRIBUTES, row.row(), "product_id"),
                        "product " + row.productId() + " is in no Product Offering row");
                continue;
            }
            List<Attribute> productAttributes = attributes.computeIfAbsent(row.productId(), id -> new ArrayList<>());
            if (productAttributes.stream().anyMatch(attribute -> attribute.name().equals(row.attributeName()))) {
                violation(DUPLICATE_ATTRIBUTE, cell(PRODUCT_ATTRIBUTES, row.row(), "attribute_name"),
                        "product " + row.productId() + " already has the attribute " + row.attributeName());
            } else {
                productAttributes.add(new Attribute(row.attributeName(), row.attributeValue()));
            }
        }
    }

    /** Rule 8: the bundles and products placed in a package, each once, in business-ID order. */
    private Map<String, BundleDefinition> bundles() {
        Map<String, BundleDefinition> bundles = new LinkedHashMap<>();
        for (String bundleId : placedBundles) {
            BundleOfferingRow first = firstBundleRows.get(bundleId);
            bundles.put(bundleId, new BundleDefinition(bundleId, first.name(), first.bundleType()));
        }
        return bundles;
    }

    private Map<String, ProductDefinition> products(WorkbookCharges charges) {
        Map<String, ProductDefinition> products = new LinkedHashMap<>();
        for (String productId : placedProducts) {
            ProductOfferingRow first = firstProductRows.get(productId);
            products.put(productId, new ProductDefinition(productId, first.name(), first.productType(),
                    attributes.getOrDefault(productId, List.of()), charges.chargeIds(productId)));
        }
        return products;
    }

    private void violation(String rule, String field, String message) {
        violations.add(new Violation(rule, field, message));
    }

    static String cell(SheetLayout sheet, int row, String column) {
        return RowCells.reference(sheet.name(), row - 1, sheet.column(column));
    }

    static String wholeRow(SheetLayout sheet, int row) {
        return RowCells.rowReference(sheet.name(), row);
    }
}
