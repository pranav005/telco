package com.catalog_service.demo.catalog.admin.definition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import com.catalog_service.demo.catalog.admin.AddPriceRequest;
import com.catalog_service.demo.catalog.admin.PriceRules;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.admin.definition.DefinitionReport.CreatedPrice;
import com.catalog_service.demo.catalog.model.BundleProduct;
import com.catalog_service.demo.catalog.model.CatalogBundle;
import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.DefinitionOutcome;
import com.catalog_service.demo.catalog.model.PackageBundle;
import com.catalog_service.demo.catalog.model.PackageStatus;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.rules.PackageStructure;
import com.catalog_service.demo.catalog.rules.PackageStructure.BundleNode;
import com.catalog_service.demo.catalog.rules.PackageStructure.PriceVersion;
import com.catalog_service.demo.catalog.rules.PackageStructure.ProductNode;
import com.catalog_service.demo.catalog.rules.PublishRules;
import com.catalog_service.demo.catalog.rules.RuleViolation;

/**
 * Validates a well-formed package definition against the catalog and works out exactly what
 * applying it writes (docs/catalog-redesign.md, section 15, steps 1, 2 and 4). It only reads the
 * {@link CatalogSnapshot}, so a dry run and a real apply get the same result, and the price checks
 * simulate the insert sequence of step 2 so a database constraint never fails at insert time.
 */
final class DefinitionPlanner {

    static final String PACKAGE_NOT_DRAFT = "PACKAGE_NOT_DRAFT";
    static final String UNKNOWN_PRODUCT = "UNKNOWN_PRODUCT";
    static final String DUPLICATE_PRODUCT = "DUPLICATE_PRODUCT";
    static final String DUPLICATE_BUNDLE = "DUPLICATE_BUNDLE";
    static final String UNREFERENCED_PRODUCT = "UNREFERENCED_PRODUCT";
    static final String MAX_SELECT_BELOW_MIN_SELECT = "S3";
    static final String PRODUCT_DIFFERS = "PRODUCT_DIFFERS";
    static final String BUNDLE_DIFFERS = "BUNDLE_DIFFERS";
    static final String MIXED_REGULAR_ENTRIES = "MIXED_REGULAR_ENTRIES";
    static final String SALE_NEEDS_VALID_FROM = "SALE_NEEDS_VALID_FROM";
    static final String PRICE_CHANGE_ON_EXISTING_PRODUCT = "PRICE_CHANGE_ON_EXISTING_PRODUCT";

    /** Everything validation found and, when it found nothing, what the apply writes. */
    record Plan(List<Violation> errors, List<Violation> conflicts, DefinitionOutcome outcome, boolean nameReplaced,
            boolean treeReplaced, List<ProductDefinition> newProducts, List<BundleDefinition> newBundles,
            List<String> reusedProducts, List<String> reusedBundles, List<CreatedPrice> newPrices,
            List<BundleNode> bundleRows, List<ProductNode> productRows, List<Violation> warnings) {
    }

    /** A product item of the tree, before its product is resolved. */
    private record Placement(String bundleId, String productId, ProductSelection selection, int displayOrder) {
    }

    /** A price entry of a new product, with its effective start. */
    private record Entry(int index, AddPriceRequest price, Instant validFrom) {
    }

    private final PackageDefinition definition;
    private final CatalogSnapshot catalog;
    private final Instant now;

    private final List<Violation> errors = new ArrayList<>();
    private final List<Violation> conflicts = new ArrayList<>();
    private final List<Violation> priceWarnings = new ArrayList<>();
    /** The first definition of each product in {@code products}, by business ID, with its index. */
    private final Map<String, Integer> defined = new LinkedHashMap<>();
    /** JSON path of the first item placing each product, and of the first occurrence of each bundle. */
    private final Map<String, String> productPaths = new LinkedHashMap<>();
    private final Map<String, String> bundlePaths = new LinkedHashMap<>();
    private final Map<String, BundleDefinition> treeBundles = new LinkedHashMap<>();
    private final List<BundleNode> bundleRows = new ArrayList<>();
    private final List<Placement> placements = new ArrayList<>();
    private final List<CreatedPrice> newPrices = new ArrayList<>();
    private final Map<String, List<PriceVersion>> newPriceVersions = new HashMap<>();

    private DefinitionPlanner(PackageDefinition definition, CatalogSnapshot catalog, Instant now) {
        this.definition = definition;
        this.catalog = catalog;
        this.now = now;
    }

    /** The business IDs of every product the definition names, in {@code products} or in an item. */
    static Set<String> productIds(PackageDefinition definition) {
        Set<String> ids = new HashSet<>();
        definition.productsOrEmpty().forEach(product -> ids.add(product.productId()));
        definition.bundlesOrEmpty().forEach(bundle -> collect(bundle, ids, new HashSet<>()));
        return ids;
    }

    /** The business IDs of every bundle in the definition's tree. */
    static Set<String> bundleIds(PackageDefinition definition) {
        Set<String> ids = new HashSet<>();
        definition.bundlesOrEmpty().forEach(bundle -> collect(bundle, new HashSet<>(), ids));
        return ids;
    }

    private static void collect(BundleDefinition bundle, Set<String> productIds, Set<String> bundleIds) {
        bundleIds.add(bundle.bundleId());
        for (DefinitionItem item : bundle.itemsOrEmpty()) {
            switch (item) {
                case ProductItem product -> productIds.add(product.productId());
                case BundleDefinition nested -> collect(nested, productIds, bundleIds);
            }
        }
    }

    static Plan plan(PackageDefinition definition, CatalogSnapshot catalog, Instant now) {
        return new DefinitionPlanner(definition, catalog, now).plan();
    }

    private Plan plan() {
        checkPackageStatus();
        indexDefinedProducts();
        List<BundleDefinition> topLevel = definition.bundlesOrEmpty();
        for (int i = 0; i < topLevel.size(); i++) {
            walk(topLevel.get(i), null, "bundles[" + i + "]", i + 1);
        }
        Set<String> reusedProducts = new TreeSet<>();
        List<ProductDefinition> newProducts = resolveProducts(reusedProducts);
        Set<String> reusedBundles = new TreeSet<>();
        List<BundleDefinition> newBundles = resolveBundles(reusedBundles);
        checkPrices();

        DefinitionOutcome outcome;
        boolean nameReplaced = false;
        boolean treeReplaced = false;
        if (catalog.existingPackage() == null) {
            outcome = DefinitionOutcome.CREATED;
        } else {
            nameReplaced = !catalog.existingPackage().getName().equals(definition.name());
            treeReplaced = !sameTreeAsStored();
            outcome = nameReplaced || treeReplaced ? DefinitionOutcome.REPLACED : DefinitionOutcome.UNCHANGED;
        }

        List<ProductNode> productRows = productRows();
        List<Violation> warnings = new ArrayList<>(priceWarnings);
        if (errors.isEmpty() && conflicts.isEmpty()) {
            warnings.addAll(publishRuleWarnings(productRows));
        }
        return new Plan(errors, conflicts, outcome, nameReplaced, treeReplaced, newProducts, newBundles,
                List.copyOf(reusedProducts), List.copyOf(reusedBundles), newPrices, bundleRows, productRows,
                warnings);
    }

    private void checkPackageStatus() {
        if (catalog.existingPackage() != null && catalog.existingPackage().getStatus() != PackageStatus.DRAFT) {
            conflicts.add(new Violation(PACKAGE_NOT_DRAFT, "packageId", "package " + definition.packageId()
                    + " is " + catalog.existingPackage().getStatus() + "; a package's structure is frozen once it"
                    + " is ACTIVE, so a definition can only create a package or replace a DRAFT one"));
        }
    }

    private void indexDefinedProducts() {
        List<ProductDefinition> products = definition.productsOrEmpty();
        for (int i = 0; i < products.size(); i++) {
            String productId = products.get(i).productId();
            Integer first = defined.putIfAbsent(productId, i);
            if (first != null) {
                errors.add(new Violation(DUPLICATE_PRODUCT, "products[" + i + "].productId", "product " + productId
                        + " is defined more than once (also at products[" + first + "])"));
            }
        }
    }

    /** Records one bundle of the tree and its items, depth first, so a parent row precedes its children. */
    private void walk(BundleDefinition bundle, String parentBundleId, String path, int displayOrder) {
        String bundleId = bundle.bundleId();
        String first = bundlePaths.putIfAbsent(bundleId, path);
        if (first == null) {
            treeBundles.put(bundleId, bundle);
        } else {
            errors.add(new Violation(DUPLICATE_BUNDLE, path + ".bundleId", "bundle " + bundleId
                    + " appears more than once in the package (also at " + first + "); a bundle appears once per"
                    + " package"));
        }
        if (bundle.maxSelect() != null && bundle.maxSelect() < bundle.minSelect()) {
            errors.add(new Violation(MAX_SELECT_BELOW_MIN_SELECT, path + ".maxSelect", "maxSelect "
                    + bundle.maxSelect() + " is below minSelect " + bundle.minSelect() + "; 0 <= minSelect <= maxSelect"));
        }
        bundleRows.add(new BundleNode(bundleId, bundle.type(), parentBundleId, bundle.required(), bundle.minSelect(),
                bundle.maxSelect(), displayOrder));

        List<DefinitionItem> items = bundle.itemsOrEmpty();
        for (int j = 0; j < items.size(); j++) {
            String itemPath = path + ".items[" + j + "]";
            switch (items.get(j)) {
                case ProductItem product -> {
                    String firstPlacement = productPaths.putIfAbsent(product.productId(), itemPath);
                    if (firstPlacement != null) {
                        errors.add(new Violation(DUPLICATE_PRODUCT, itemPath + ".productId", "product "
                                + product.productId() + " appears more than once in the package (also at "
                                + firstPlacement + "); a product sits in one bundle per package"));
                    }
                    placements.add(new Placement(bundleId, product.productId(), product.selectionOrDefault(), j + 1));
                }
                case BundleDefinition nested -> walk(nested, bundleId, itemPath, j + 1);
            }
        }
    }

    /** New products in business-ID order (their insert order); reused ones are added to {@code reused}. */
    private List<ProductDefinition> resolveProducts(Set<String> reused) {
        for (Map.Entry<String, String> placed : productPaths.entrySet()) {
            String productId = placed.getKey();
            if (defined.containsKey(productId)) {
                continue;
            }
            if (catalog.products().containsKey(productId)) {
                reused.add(productId);
            } else {
                errors.add(new Violation(UNKNOWN_PRODUCT, placed.getValue() + ".productId", "product " + productId
                        + " is neither defined in products nor an existing catalog product"));
            }
        }

        List<ProductDefinition> created = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : defined.entrySet()) {
            String productId = entry.getKey();
            int index = entry.getValue();
            ProductDefinition product = definition.productsOrEmpty().get(index);
            if (!productPaths.containsKey(productId)) {
                errors.add(new Violation(UNREFERENCED_PRODUCT, "products[" + index + "].productId", "product "
                        + productId + " is defined but no bundle item of the package refers to it"));
                continue;
            }
            CatalogProduct existing = catalog.products().get(productId);
            if (existing == null) {
                created.add(product);
                continue;
            }
            reused.add(productId);
            List<String> differences = new ArrayList<>();
            if (!existing.getName().equals(product.name())) {
                differences.add("name");
            }
            if (existing.getProductType() != product.productType()) {
                differences.add("productType");
            }
            if (!catalog.attributesOf(productId).equals(product.attributesOrEmpty())) {
                differences.add("attributes");
            }
            if (!differences.isEmpty()) {
                conflicts.add(new Violation(PRODUCT_DIFFERS, "products[" + index + "]", "product " + productId
                        + " already exists with a different " + String.join(", ", differences) + "; a definition"
                        + " reuses an identical product or creates a new one, and never changes an existing one"));
            }
        }
        created.sort(Comparator.comparing(ProductDefinition::productId));
        return created;
    }

    private List<BundleDefinition> resolveBundles(Set<String> reused) {
        List<BundleDefinition> created = new ArrayList<>();
        for (BundleDefinition bundle : treeBundles.values()) {
            CatalogBundle existing = catalog.bundles().get(bundle.bundleId());
            if (existing == null) {
                created.add(bundle);
                continue;
            }
            reused.add(bundle.bundleId());
            List<String> differences = new ArrayList<>();
            if (!existing.getName().equals(bundle.name())) {
                differences.add("name");
            }
            if (existing.getBundleType() != bundle.type()) {
                differences.add("type");
            }
            if (!differences.isEmpty()) {
                conflicts.add(new Violation(BUNDLE_DIFFERS, bundlePaths.get(bundle.bundleId()), "bundle "
                        + bundle.bundleId() + " already exists with a different " + String.join(", ", differences)
                        + "; a definition reuses an identical bundle or creates a new one, and never changes an"
                        + " existing one"));
            }
        }
        created.sort(Comparator.comparing(BundleDefinition::bundleId));
        return created;
    }

    private void checkPrices() {
        for (Map.Entry<String, Integer> entry : defined.entrySet()) {
            int index = entry.getValue();
            ProductDefinition product = definition.productsOrEmpty().get(index);
            String path = "products[" + index + "].prices";
            checkPriceShape(product, path);
            if (catalog.products().containsKey(product.productId())) {
                matchStoredVersions(product, path);
            } else {
                planNewPrices(product, path);
            }
        }
    }

    /**
     * The two checks that apply to every product, new or existing: a sale needs both dates, and an
     * undated regular entry stands alone.
     */
    private void checkPriceShape(ProductDefinition product, String path) {
        List<AddPriceRequest> prices = product.pricesOrEmpty();
        int undatedRegular = 0;
        int datedRegular = 0;
        for (int j = 0; j < prices.size(); j++) {
            AddPriceRequest price = prices.get(j);
            if (price.validTo() != null && price.validFrom() == null) {
                errors.add(new Violation(SALE_NEEDS_VALID_FROM, path + "[" + j + "].validFrom", "an entry with validTo"
                        + " is a sale and needs validFrom too: a sale starting at apply time would start at a"
                        + " different instant on every re-apply"));
            } else if (price.validTo() == null) {
                if (price.validFrom() == null) {
                    undatedRegular++;
                } else {
                    datedRegular++;
                }
            }
        }
        if (undatedRegular > 1 || (undatedRegular == 1 && datedRegular > 0)) {
            errors.add(new Violation(MIXED_REGULAR_ENTRIES, path, "product " + product.productId() + " has "
                    + undatedRegular + " regular entries without validFrom and " + datedRegular + " with one; at"
                    + " most one regular entry may omit validFrom, and only when no regular entry has one"));
        }
    }

    /**
     * Price entries of an existing product must each match a stored version (step 2); they are
     * never re-validated against the current time, so an unchanged definition stays UNCHANGED.
     */
    private void matchStoredVersions(ProductDefinition product, String path) {
        List<ProductPrice> stored = catalog.pricesOf(product.productId());
        List<AddPriceRequest> prices = product.pricesOrEmpty();
        for (int j = 0; j < prices.size(); j++) {
            AddPriceRequest price = prices.get(j);
            if (price.validTo() != null && price.validFrom() == null) {
                continue;
            }
            boolean matches = stored.stream().anyMatch(version -> sameTerms(version, price) && matchesPeriod(version, price));
            if (!matches) {
                conflicts.add(new Violation(PRICE_CHANGE_ON_EXISTING_PRODUCT, path + "[" + j + "]", "product "
                        + product.productId() + " already exists and this entry matches none of its stored price"
                        + " versions; a definition never changes an existing product's prices, so change them with"
                        + " POST /admin/products/" + product.productId() + "/prices"));
            }
        }
    }

    /**
     * A sale matches a stored sale with the same dates; a dated regular entry a stored regular
     * version with the same {@code validFrom} (its {@code valid_to} is set later by auto-close);
     * an undated regular entry the regular version in effect now, whatever sale is running.
     */
    private boolean matchesPeriod(ProductPrice version, AddPriceRequest price) {
        if (price.validTo() != null) {
            return version.getKind() == PriceKind.SALE && version.getValidFrom().equals(price.validFrom())
                    && version.getValidTo().equals(price.validTo());
        }
        if (version.getKind() != PriceKind.REGULAR) {
            return false;
        }
        if (price.validFrom() != null) {
            return version.getValidFrom().equals(price.validFrom());
        }
        return !version.getValidFrom().isAfter(now) && (version.getValidTo() == null || version.getValidTo().isAfter(now));
    }

    private static boolean sameTerms(ProductPrice version, AddPriceRequest price) {
        return version.getChargeType() == price.chargeType() && version.getAmount().compareTo(price.amount()) == 0
                && version.getCurrency().equals(price.currency())
                && Objects.equals(version.getInstallments(), price.installments());
    }

    /**
     * The price API's checks for each entry of a new product, then the insert sequence of step 2
     * simulated: regular entries in {@code validFrom} order, each closing the one before at its
     * start, and sales as they are.
     */
    private void planNewPrices(ProductDefinition product, String path) {
        List<AddPriceRequest> prices = product.pricesOrEmpty();
        if (!prices.isEmpty()) {
            errors.addAll(PriceRules.paymentProductOnly(product.productId(), product.productType(), path));
        }
        List<Entry> regulars = new ArrayList<>();
        List<Entry> sales = new ArrayList<>();
        for (int j = 0; j < prices.size(); j++) {
            AddPriceRequest price = prices.get(j);
            if (price.validTo() != null && price.validFrom() == null) {
                continue;
            }
            Instant validFrom = price.validFrom() == null ? now : price.validFrom();
            errors.addAll(PriceRules.versionViolations(price.chargeType(), price.installments(), validFrom,
                    price.validTo(), now, path + "[" + j + "]."));
            if (price.validTo() == null) {
                regulars.add(new Entry(j, price, validFrom));
            } else if (price.validTo().isAfter(validFrom)) {
                sales.add(new Entry(j, price, validFrom));
            }
        }

        regulars.sort(Comparator.comparing(Entry::validFrom));
        for (int k = 1; k < regulars.size(); k++) {
            Entry previous = regulars.get(k - 1);
            Entry current = regulars.get(k);
            // Two undated entries both start at apply time; MIXED_REGULAR_ENTRIES already reports them.
            if (current.validFrom().equals(previous.validFrom()) && current.price().validFrom() != null
                    && previous.price().validFrom() != null) {
                errors.add(new Violation(PriceRules.PRICE_OVERLAP, path + "[" + current.index() + "].validFrom",
                        "regular entries prices[" + previous.index() + "] and prices[" + current.index() + "] of "
                                + product.productId() + " both start at " + current.validFrom()
                                + ", so neither can close the other"));
            }
        }
        sales.sort(Comparator.comparing(Entry::validFrom));
        Entry longest = null;
        for (Entry sale : sales) {
            if (longest != null && sale.validFrom().isBefore(longest.price().validTo())) {
                errors.add(new Violation(PriceRules.SALE_OVERLAP, path + "[" + sale.index() + "].validFrom",
                        "sale prices[" + sale.index() + "] of " + product.productId() + " overlaps sale prices["
                                + longest.index() + "]; a product has at most one sale at any instant"));
            }
            if (longest == null || sale.price().validTo().isAfter(longest.price().validTo())) {
                longest = sale;
            }
        }

        List<PriceVersion> versions = new ArrayList<>();
        for (int k = 0; k < regulars.size(); k++) {
            Entry regular = regulars.get(k);
            Instant validTo = k + 1 < regulars.size() ? regulars.get(k + 1).validFrom() : null;
            newPrices.add(created(product.productId(), PriceKind.REGULAR, regular, validTo));
            versions.add(new PriceVersion(PriceKind.REGULAR, regular.price().currency(), regular.validFrom(), validTo));
        }
        for (Entry sale : sales) {
            newPrices.add(created(product.productId(), PriceKind.SALE, sale, sale.price().validTo()));
            versions.add(new PriceVersion(PriceKind.SALE, sale.price().currency(), sale.validFrom(),
                    sale.price().validTo()));
            // The regular entries cover every instant from the first one's start on.
            boolean regularAfterSale = !regulars.isEmpty()
                    && !regulars.getFirst().validFrom().isAfter(sale.price().validTo());
            if (!regularAfterSale) {
                priceWarnings.add(PriceRules.noRegularPriceAfterSale(product.productId(), sale.price().validTo(),
                        path + "[" + sale.index() + "].validTo"));
            }
        }
        newPriceVersions.put(product.productId(), versions);
    }

    private static CreatedPrice created(String productId, PriceKind kind, Entry entry, Instant validTo) {
        AddPriceRequest price = entry.price();
        return new CreatedPrice(productId, kind, price.chargeType(), price.amount(), price.currency(),
                price.installments(), entry.validFrom(), validTo);
    }

    private boolean sameTreeAsStored() {
        record BundleRow(String bundleId, String parentBundleId, boolean required, int minSelect, Integer maxSelect,
                int displayOrder) {
        }
        record ProductRow(String bundleId, String productId, ProductSelection selection, int displayOrder) {
        }
        Set<BundleRow> stored = new HashSet<>();
        for (PackageBundle row : catalog.storedBundles()) {
            stored.add(new BundleRow(row.getBundleId(), row.getParentBundleId(), row.isRequired(), row.getMinSelect(),
                    row.getMaxSelect(), row.getDisplayOrder()));
        }
        Set<BundleRow> planned = new HashSet<>();
        for (BundleNode node : bundleRows) {
            planned.add(new BundleRow(node.bundleId(), node.parentBundleId(), node.required(), node.minSelect(),
                    node.maxSelect(), node.displayOrder()));
        }
        Set<ProductRow> storedProducts = new HashSet<>();
        for (BundleProduct row : catalog.storedPlacements()) {
            storedProducts.add(new ProductRow(row.getBundleId(), row.getProductId(), row.getSelection(),
                    row.getDisplayOrder()));
        }
        Set<ProductRow> plannedProducts = new HashSet<>();
        for (Placement placement : placements) {
            plannedProducts.add(new ProductRow(placement.bundleId(), placement.productId(), placement.selection(),
                    placement.displayOrder()));
        }
        // Rows are unique within a package (database constraints, and duplicates in a definition
        // are errors), so comparing them as sets compares the trees.
        return stored.equals(planned) && storedProducts.equals(plannedProducts);
    }

    /** The tree's product rows with each product's type and active flag, from the definition or the catalog. */
    private List<ProductNode> productRows() {
        List<ProductNode> rows = new ArrayList<>();
        for (Placement placement : placements) {
            CatalogProductType type;
            boolean active;
            CatalogProduct existing = catalog.products().get(placement.productId());
            Integer index = defined.get(placement.productId());
            if (existing != null) {
                type = existing.getProductType();
                active = existing.isActive();
            } else if (index != null) {
                type = definition.productsOrEmpty().get(index).productType();
                active = true;
            } else {
                continue;
            }
            rows.add(new ProductNode(placement.bundleId(), placement.productId(), type, placement.selection(), active,
                    placement.displayOrder()));
        }
        return rows;
    }

    /**
     * The publish rules activate would reject now, on the tree as it will be stored, each pointing
     * at the definition's JSON path of the bundle or product it concerns.
     */
    private List<Violation> publishRuleWarnings(List<ProductNode> productRows) {
        Map<String, List<PriceVersion>> prices = new HashMap<>();
        Set<String> productIds = new LinkedHashSet<>();
        productRows.forEach(row -> productIds.add(row.productId()));
        for (String productId : productIds) {
            List<PriceVersion> versions = newPriceVersions.get(productId);
            if (versions == null) {
                versions = catalog.pricesOf(productId).stream()
                        .map(price -> new PriceVersion(price.getKind(), price.getCurrency(), price.getValidFrom(),
                                price.getValidTo()))
                        .toList();
            }
            prices.put(productId, versions);
        }
        List<Violation> warnings = new ArrayList<>();
        for (RuleViolation violation : PublishRules.check(new PackageStructure(bundleRows, productRows, prices), now)) {
            String field = violation.productId() != null ? productPaths.get(violation.productId())
                    : violation.bundleId() != null ? bundlePaths.get(violation.bundleId()) : null;
            warnings.add(new Violation(violation.rule(), field, violation.message()));
        }
        return warnings;
    }
}
