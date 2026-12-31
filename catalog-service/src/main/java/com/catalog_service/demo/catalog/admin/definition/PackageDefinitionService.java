package com.catalog_service.demo.catalog.admin.definition;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import com.catalog_service.demo.catalog.admin.AddPriceRequest;
import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.AdminProductService;
import com.catalog_service.demo.catalog.admin.DatabaseErrors;
import com.catalog_service.demo.catalog.admin.PriceRules;
import com.catalog_service.demo.catalog.admin.PriceVersionWriter;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.admin.definition.DefinitionPlanner.Plan;
import com.catalog_service.demo.catalog.admin.definition.DefinitionReport.CreatedPrice;
import com.catalog_service.demo.catalog.model.BundleProduct;
import com.catalog_service.demo.catalog.model.CatalogBundle;
import com.catalog_service.demo.catalog.model.CatalogPackage;
import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.DefinitionOutcome;
import com.catalog_service.demo.catalog.model.ImportChannel;
import com.catalog_service.demo.catalog.model.ImportRun;
import com.catalog_service.demo.catalog.model.ImportRunPackage;
import com.catalog_service.demo.catalog.model.PackageBundle;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductAttribute;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.repository.BundleProductRepository;
import com.catalog_service.demo.catalog.repository.CatalogBundleRepository;
import com.catalog_service.demo.catalog.repository.CatalogPackageRepository;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.ImportRunPackageRepository;
import com.catalog_service.demo.catalog.repository.ImportRunRepository;
import com.catalog_service.demo.catalog.repository.PackageBundleRepository;
import com.catalog_service.demo.catalog.repository.ProductAttributeRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;
import com.catalog_service.demo.catalog.rules.PackageStructure.BundleNode;
import com.catalog_service.demo.catalog.rules.PackageStructure.ProductNode;

/**
 * Applies and exports package definitions (docs/catalog-redesign.md, section 15). Applying
 * validates the whole definition and writes it in one transaction that first locks the package
 * row: {@code SELECT ... FOR UPDATE} on an existing package, or inserting a new package's row,
 * which is rolled back with everything else on any error.
 */
@Service
public class PackageDefinitionService {

    static final String UNKNOWN_PACKAGE = "UNKNOWN_PACKAGE";
    static final String CONCURRENT_CHANGE = "CONCURRENT_CHANGE";

    private final CatalogPackageRepository packages;
    private final CatalogProductRepository products;
    private final ProductAttributeRepository attributes;
    private final ProductPriceRepository prices;
    private final CatalogBundleRepository bundles;
    private final PackageBundleRepository packageBundles;
    private final BundleProductRepository bundleProducts;
    private final ImportRunRepository importRuns;
    private final ImportRunPackageRepository importRunPackages;
    private final PriceVersionWriter priceWriter;
    private final TransactionOperations transactions;
    private final Clock clock;

    public PackageDefinitionService(CatalogPackageRepository packages, CatalogProductRepository products,
            ProductAttributeRepository attributes, ProductPriceRepository prices, CatalogBundleRepository bundles,
            PackageBundleRepository packageBundles, BundleProductRepository bundleProducts,
            ImportRunRepository importRuns, ImportRunPackageRepository importRunPackages,
            PriceVersionWriter priceWriter, TransactionOperations transactions, Clock clock) {
        this.packages = packages;
        this.products = products;
        this.attributes = attributes;
        this.prices = prices;
        this.bundles = bundles;
        this.packageBundles = packageBundles;
        this.bundleProducts = bundleProducts;
        this.importRuns = importRuns;
        this.importRunPackages = importRunPackages;
        this.priceWriter = priceWriter;
        this.transactions = transactions;
        this.clock = clock;
    }

    /**
     * Validates {@code definition} and, unless {@code dryRun}, applies it (section 15, steps 1-5).
     * Errors are 422 (listing every 409 conflict too) or 409; nothing is written then. A unique
     * violation from a concurrent create of the same package, product or bundle, a deadlock or a
     * serialization failure is a 409 asking to retry, including one raised at commit.
     */
    public DefinitionReport apply(PackageDefinition definition, boolean dryRun) {
        try {
            return transactions.execute(status -> applyInTransaction(definition, dryRun));
        } catch (AdminApiException e) {
            throw e;
        } catch (RuntimeException e) {
            String state = DatabaseErrors.sqlState(e);
            if (DatabaseErrors.UNIQUE_VIOLATION.equals(state) || DatabaseErrors.DEADLOCK_DETECTED.equals(state)
                    || DatabaseErrors.SERIALIZATION_FAILURE.equals(state)) {
                throw AdminApiException.conflict("Package " + definition.packageId() + " was changed concurrently",
                        new Violation(CONCURRENT_CHANGE, null, "another request created or changed package "
                                + definition.packageId() + " or one of its products or bundles at the same time;"
                                + " nothing was written, retry the request"));
            }
            throw e;
        }
    }

    private DefinitionReport applyInTransaction(PackageDefinition definition, boolean dryRun) {
        Instant now = PriceRules.now(clock);
        String packageId = definition.packageId();
        CatalogPackage existing = (dryRun ? packages.findByPackageId(packageId)
                : packages.findForUpdateByPackageId(packageId)).orElse(null);
        CatalogPackage pkg = existing;
        if (existing == null && !dryRun) {
            // Inserting the row takes the package's lock; any error below rolls it back.
            pkg = packages.saveAndFlush(new CatalogPackage(packageId, definition.name()));
        }

        Plan plan = DefinitionPlanner.plan(definition, snapshot(definition, existing), now);
        if (!plan.errors().isEmpty()) {
            List<Violation> all = new ArrayList<>(plan.errors());
            all.addAll(plan.conflicts());
            throw AdminApiException.unprocessable("Package definition " + packageId + " breaks catalog rules", all);
        }
        if (!plan.conflicts().isEmpty()) {
            throw AdminApiException.conflict("Package definition " + packageId + " conflicts with the catalog",
                    plan.conflicts());
        }

        if (!dryRun) {
            write(definition, plan, pkg);
            ImportRun run = importRuns.save(new ImportRun(ImportChannel.JSON, null, AdminProductService.CREATED_BY));
            importRunPackages.save(new ImportRunPackage(run.getId(), packageId, plan.outcome(),
                    DefinitionHash.sha256(definition)));
            // Surface any constraint failure here rather than at commit.
            importRunPackages.flush();
        }

        return new DefinitionReport(packageId, plan.outcome(), dryRun,
                new DefinitionReport.Created(plan.newProducts().stream().map(ProductDefinition::productId).toList(),
                        plan.newBundles().stream().map(BundleDefinition::bundleId).toList(), plan.newPrices()),
                new DefinitionReport.Reused(plan.reusedProducts(), plan.reusedBundles()),
                new DefinitionReport.Replaced(plan.nameReplaced(), plan.treeReplaced()), plan.warnings());
    }

    private CatalogSnapshot snapshot(PackageDefinition definition, CatalogPackage existing) {
        Map<String, CatalogProduct> knownProducts = byId(
                findAll(DefinitionPlanner.productIds(definition), products::findByProductIdIn),
                CatalogProduct::getProductId);
        Map<String, Map<String, String>> knownAttributes = new HashMap<>();
        for (ProductAttribute attribute : findAll(knownProducts.keySet(), attributes::findByProductIdIn)) {
            knownAttributes.computeIfAbsent(attribute.getProductId(), id -> new TreeMap<>())
                    .put(attribute.getName(), attribute.getValue());
        }
        Map<String, List<ProductPrice>> knownPrices = findAll(knownProducts.keySet(), prices::findByProductIdIn)
                .stream().collect(Collectors.groupingBy(ProductPrice::getProductId));
        Map<String, CatalogBundle> knownBundles = byId(
                findAll(DefinitionPlanner.bundleIds(definition), bundles::findByBundleIdIn), CatalogBundle::getBundleId);
        List<PackageBundle> storedBundles = existing == null ? List.of()
                : packageBundles.findByPackageId(existing.getPackageId());
        List<BundleProduct> storedPlacements = existing == null ? List.of()
                : bundleProducts.findByPackageId(existing.getPackageId());
        return new CatalogSnapshot(existing, storedBundles, storedPlacements, knownProducts, knownAttributes,
                knownPrices, knownBundles);
    }

    /**
     * Step 2: new products and bundles in business-ID order (so concurrent applies creating the
     * same ones lock them in the same order), their prices the way the price API stores them, then
     * the package's name and tree where they differ.
     */
    private void write(PackageDefinition definition, Plan plan, CatalogPackage pkg) {
        for (ProductDefinition product : plan.newProducts()) {
            products.save(new CatalogProduct(product.productId(), product.name(), product.productType()));
            attributes.saveAll(product.attributesOrEmpty().entrySet().stream()
                    .map(attribute -> new ProductAttribute(product.productId(), attribute.getKey(), attribute.getValue()))
                    .toList());
        }
        for (BundleDefinition bundle : plan.newBundles()) {
            bundles.save(new CatalogBundle(bundle.bundleId(), bundle.name(), bundle.type()));
        }
        bundles.flush();
        for (CreatedPrice price : plan.newPrices()) {
            // A regular version is inserted open-ended; the next one closes it, as in the price API.
            priceWriter.insert(price.productId(), price.kind(), price.chargeType(), price.amount(), price.currency(),
                    price.installments(), price.validFrom(), price.kind() == PriceKind.SALE ? price.validTo() : null,
                    AdminProductService.CREATED_BY);
        }

        if (plan.outcome() == DefinitionOutcome.REPLACED && plan.nameReplaced()) {
            pkg.rename(definition.name());
            packages.flush();
        }
        if (plan.outcome() == DefinitionOutcome.REPLACED && plan.treeReplaced()) {
            bundleProducts.deleteByPackageId(pkg.getPackageId());
            packageBundles.deleteByPackageId(pkg.getPackageId());
        }
        if (plan.outcome() == DefinitionOutcome.CREATED || plan.treeReplaced()) {
            // Bundle rows come parent first, as the composite parent key needs.
            for (BundleNode row : plan.bundleRows()) {
                packageBundles.save(new PackageBundle(pkg.getPackageId(), row.bundleId(), row.parentBundleId(),
                        row.required(), row.minSelect(), row.maxSelect(), row.displayOrder()));
            }
            for (ProductNode row : plan.productRows()) {
                bundleProducts.save(new BundleProduct(pkg.getPackageId(), row.bundleId(), row.productId(),
                        row.displayOrder(), row.selection()));
            }
            bundleProducts.flush();
        }
    }

    /**
     * {@code GET /admin/package-definitions/{packageId}}: any package, whatever its status, as a
     * definition that re-applies as UNCHANGED. Every stored price version becomes a dated entry:
     * sales keep their {@code validTo}, regular versions are written without one (section 15).
     */
    @Transactional(readOnly = true)
    public PackageDefinition export(String packageId) {
        CatalogPackage pkg = packages.findByPackageId(packageId)
                .orElseThrow(() -> AdminApiException.notFound("Package " + packageId + " does not exist",
                        new Violation(UNKNOWN_PACKAGE, null, "no package with business ID " + packageId)));
        List<PackageBundle> bundleRows = packageBundles.findByPackageId(packageId);
        List<BundleProduct> productRows = bundleProducts.findByPackageId(packageId);
        Map<String, CatalogBundle> bundleById = byId(
                findAll(bundleRows.stream().map(PackageBundle::getBundleId).toList(), bundles::findByBundleIdIn),
                CatalogBundle::getBundleId);
        List<String> productIds = productRows.stream().map(BundleProduct::getProductId).distinct().toList();

        Map<String, List<ExportItem>> itemsOf = new HashMap<>();
        for (PackageBundle row : bundleRows) {
            if (row.getParentBundleId() != null) {
                itemsOf.computeIfAbsent(row.getParentBundleId(), id -> new ArrayList<>())
                        .add(new ExportItem(row.getDisplayOrder(), row, null));
            }
        }
        for (BundleProduct row : productRows) {
            itemsOf.computeIfAbsent(row.getBundleId(), id -> new ArrayList<>())
                    .add(new ExportItem(row.getDisplayOrder(), null, row));
        }
        List<BundleDefinition> topLevel = bundleRows.stream()
                .filter(row -> row.getParentBundleId() == null)
                .sorted(Comparator.comparingInt(PackageBundle::getDisplayOrder))
                .map(row -> exportBundle(row, bundleById, itemsOf, new HashSet<>()))
                .toList();

        Map<String, Map<String, String>> attributesOf = new HashMap<>();
        for (ProductAttribute attribute : findAll(productIds, attributes::findByProductIdIn)) {
            attributesOf.computeIfAbsent(attribute.getProductId(), id -> new TreeMap<>())
                    .put(attribute.getName(), attribute.getValue());
        }
        Map<String, List<ProductPrice>> pricesOf = findAll(productIds, prices::findByProductIdIn).stream()
                .collect(Collectors.groupingBy(ProductPrice::getProductId));
        List<ProductDefinition> productDefinitions = findAll(productIds, products::findByProductIdIn).stream()
                .sorted(Comparator.comparing(CatalogProduct::getProductId))
                .map(product -> new ProductDefinition(product.getProductId(), product.getName(),
                        product.getProductType(), attributesOf.getOrDefault(product.getProductId(), Map.of()),
                        pricesOf.getOrDefault(product.getProductId(), List.of()).stream()
                                .sorted(Comparator.comparing(ProductPrice::getValidFrom)
                                        .thenComparing(ProductPrice::getKind))
                                .map(PackageDefinitionService::asEntry)
                                .toList()))
                .toList();

        return new PackageDefinition(PackageDefinition.SCHEMA_VERSION, pkg.getPackageId(), pkg.getName(),
                productDefinitions, topLevel);
    }

    /** A bundle's item while exporting: a child bundle row or a product, with its display order. */
    private record ExportItem(int displayOrder, PackageBundle bundle, BundleProduct product) {
    }

    private static BundleDefinition exportBundle(PackageBundle row, Map<String, CatalogBundle> bundleById,
            Map<String, List<ExportItem>> itemsOf, Set<String> path) {
        // Stored rows come from definitions and cannot form a cycle; the guard keeps a hand-made one finite.
        path.add(row.getBundleId());
        List<DefinitionItem> items = new ArrayList<>();
        itemsOf.getOrDefault(row.getBundleId(), List.of()).stream()
                .sorted(Comparator.comparingInt(ExportItem::displayOrder))
                .forEach(item -> {
                    if (item.product() != null) {
                        items.add(new ProductItem(item.product().getProductId(), item.product().getSelection()));
                    } else if (!path.contains(item.bundle().getBundleId())) {
                        items.add(exportBundle(item.bundle(), bundleById, itemsOf, new HashSet<>(path)));
                    }
                });
        CatalogBundle bundle = bundleById.get(row.getBundleId());
        return new BundleDefinition(row.getBundleId(), bundle.getName(), bundle.getBundleType(), row.isRequired(),
                row.getMinSelect(), row.getMaxSelect(), items);
    }

    private static AddPriceRequest asEntry(ProductPrice price) {
        return new AddPriceRequest(price.getChargeType(), price.getAmount(), price.getCurrency(),
                price.getInstallments(), price.getValidFrom(),
                price.getKind() == PriceKind.SALE ? price.getValidTo() : null);
    }

    private static <T> List<T> findAll(Collection<String> ids, Function<Collection<String>, List<T>> finder) {
        return ids.isEmpty() ? List.of() : finder.apply(ids);
    }

    private static <T> Map<String, T> byId(List<T> rows, Function<T, String> id) {
        Map<String, T> map = new LinkedHashMap<>();
        rows.forEach(row -> map.put(id.apply(row), row));
        return map;
    }
}
