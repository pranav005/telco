package com.catalog_service.demo.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.catalog_service.demo.catalog.model.BundleProduct;
import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogBundle;
import com.catalog_service.demo.catalog.model.CatalogPackage;
import com.catalog_service.demo.catalog.model.CatalogProduct;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PackageBundle;
import com.catalog_service.demo.catalog.model.ProductAttribute;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.model.ProductPrice;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.model.Release;
import com.catalog_service.demo.catalog.model.ReleaseStatus;
import com.catalog_service.demo.catalog.model.SubscriptionType;
import com.catalog_service.demo.catalog.model.UsageUnit;
import com.catalog_service.demo.catalog.repository.BundleProductRepository;
import com.catalog_service.demo.catalog.repository.CatalogBundleRepository;
import com.catalog_service.demo.catalog.repository.CatalogPackageRepository;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.PackageBundleRepository;
import com.catalog_service.demo.catalog.repository.ProductAttributeRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;
import com.catalog_service.demo.catalog.repository.ReleaseRepository;
import com.catalog_service.demo.models.Product;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;

/**
 * Entities and repositories for the V4 catalog tables (docs/catalog-redesign.md, sections 4 and
 * 5). The context starts with {@code ddl-auto=validate}, so every mapping matches the migration.
 * The test is not transactional: every repository call commits, and every read comes from a fresh
 * persistence context, so values are really reloaded from Postgres.
 */
@SpringBootTest
@Testcontainers
class CatalogRepositoriesIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String EXCLUSION_VIOLATION = "23P01";

    private static final Instant JAN_1 = Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant JAN_15_10H = Instant.parse("2027-01-15T10:00:00Z");
    private static final Instant JAN_20 = Instant.parse("2027-01-20T00:00:00Z");

    /** The release every row belongs to unless a test names another; saved before each test. */
    private static final String R1 = "1.0";

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private ReleaseRepository releases;
    @Autowired
    private CatalogPackageRepository packages;
    @Autowired
    private CatalogBundleRepository bundles;
    @Autowired
    private CatalogProductRepository products;
    @Autowired
    private PackageBundleRepository packageBundles;
    @Autowired
    private BundleProductRepository bundleProducts;
    @Autowired
    private ProductAttributeRepository attributes;
    @Autowired
    private ProductPriceRepository prices;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private Environment environment;

    @BeforeEach
    void emptyCatalogTablesAndSaveTheFirstRelease() {
        jdbc.execute("""
                TRUNCATE product_price, product_attribute, bundle_product, package_bundle,
                         product, bundle, package, release RESTART IDENTITY
                """);
        releases.save(new Release(R1, 0, "release-1.0.xlsx", "test"));
    }

    @Test
    void contextValidatesTheNewEntitiesAgainstTheSchemaNextToTheOldModel() {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");

        List<Class<?>> mapped = entityManagerFactory.getMetamodel().getEntities().stream()
                .<Class<?>>map(EntityType::getJavaType)
                .toList();
        assertThat(mapped).contains(Release.class, CatalogPackage.class, CatalogBundle.class, CatalogProduct.class,
                PackageBundle.class, BundleProduct.class, ProductAttribute.class, ProductPrice.class,
                Product.class);
    }

    @Test
    void savesAndReloadsTheIphoneExample() {
        packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 1, "iPhone 17 Blue", true, SubscriptionType.DEVICE, R1));
        bundles.saveAll(List.of(
                new CatalogBundle("BND_IPHONE_17_BLUE_SPEC", "iPhone 17 Blue", BundleType.SPECIFICATION, R1),
                new CatalogBundle("BND_PAYMENT_OPTIONS", "Payment options", BundleType.PAYMENT, R1),
                new CatalogBundle("BND_DEVICE_INSURANCE", "Device insurance", BundleType.SERVICE, R1)));
        packageBundles.saveAll(List.of(
                new PackageBundle("PKG_IPHONE_17_BLUE", R1, "BND_IPHONE_17_BLUE_SPEC", null, 1, 1, 1),
                new PackageBundle("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", null, 1, 1, 2),
                new PackageBundle("PKG_IPHONE_17_BLUE", R1, "BND_DEVICE_INSURANCE", null, 1, 1, 3)));
        products.saveAll(List.of(
                new CatalogProduct("SPEC_IPHONE_17_BLUE", "iPhone 17 Blue", CatalogProductType.SPECIFICATION, R1),
                new CatalogProduct("PO_OTC_IPHONE_17", "One-time payment", CatalogProductType.PAYMENT, R1),
                new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1),
                new CatalogProduct("PO_24_IPHONE_17", "24 monthly payments", CatalogProductType.PAYMENT, R1),
                new CatalogProduct("PO_36_IPHONE_17", "36 monthly payments", CatalogProductType.PAYMENT, R1),
                new CatalogProduct("PO_INS_MONTHLY_IP17", "Device insurance", CatalogProductType.PAYMENT, R1)));
        bundleProducts.saveAll(List.of(
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_IPHONE_17_BLUE_SPEC", "SPEC_IPHONE_17_BLUE", 1),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", 1),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 2),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", 3),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", 4),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", 1)));
        attributes.saveAll(List.of(
                new ProductAttribute("SPEC_IPHONE_17_BLUE", "RAM", "8 GB", R1),
                new ProductAttribute("SPEC_IPHONE_17_BLUE", "Storage", "256 GB", R1),
                new ProductAttribute("SPEC_IPHONE_17_BLUE", "imageUrl", "https://cdn.example/iphone17-blue.png", R1)));
        prices.saveAll(List.of(
                new ProductPrice("PO_OTC_IPHONE_17", "CHG_OTC_IPHONE_17", PriceKind.REGULAR, ChargeType.ONE_TIME, null,
                        null, null, null, new BigDecimal("79900.00"), "INR", JAN_1, null, "test"),
                monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, "7000.00", 12, JAN_1, null),
                monthly("PO_24_IPHONE_17", "CHG_24_IPHONE_17", PriceKind.REGULAR, "3700.00", 24, JAN_1, null),
                monthly("PO_36_IPHONE_17", "CHG_36_IPHONE_17", PriceKind.REGULAR, "2600.00", 36, JAN_1, null),
                monthly("PO_INS_MONTHLY_IP17", "CHG_INS_MONTHLY_IP17", PriceKind.REGULAR, "299.00", null, JAN_1,
                        null)));

        CatalogPackage pkg = packages.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", R1).orElseThrow();
        assertThat(pkg.getName()).isEqualTo("iPhone 17 Blue");
        assertThat(pkg.isInSales()).isTrue();
        assertThat(pkg.getSubscriptionType()).isEqualTo(SubscriptionType.DEVICE);
        assertThat(pkg.getCreatedAt()).isNotNull();

        assertThat(bundles.findAll())
                .extracting(CatalogBundle::getBundleId, CatalogBundle::getName, CatalogBundle::getBundleType)
                .containsExactlyInAnyOrder(
                        tuple("BND_IPHONE_17_BLUE_SPEC", "iPhone 17 Blue", BundleType.SPECIFICATION),
                        tuple("BND_PAYMENT_OPTIONS", "Payment options", BundleType.PAYMENT),
                        tuple("BND_DEVICE_INSURANCE", "Device insurance", BundleType.SERVICE));
        assertThat(bundles.findByBundleId("BND_PAYMENT_OPTIONS").orElseThrow().getCreatedAt()).isNotNull();

        assertThat(packageBundles.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", R1))
                .extracting(PackageBundle::getPackageId, PackageBundle::getBundleId, PackageBundle::getParentBundleId,
                        PackageBundle::getMinSelect, PackageBundle::getMaxSelect,
                        PackageBundle::getDisplayOrder)
                .containsExactlyInAnyOrder(
                        tuple("PKG_IPHONE_17_BLUE", "BND_IPHONE_17_BLUE_SPEC", null, 1, 1, 1),
                        tuple("PKG_IPHONE_17_BLUE", "BND_PAYMENT_OPTIONS", null, 1, 1, 2),
                        tuple("PKG_IPHONE_17_BLUE", "BND_DEVICE_INSURANCE", null, 1, 1, 3));

        List<BundleProduct> placements = bundleProducts.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", R1);
        assertThat(placements)
                .extracting(BundleProduct::getBundleId, BundleProduct::getProductId, BundleProduct::getDisplayOrder)
                .containsExactlyInAnyOrder(
                        tuple("BND_IPHONE_17_BLUE_SPEC", "SPEC_IPHONE_17_BLUE", 1),
                        tuple("BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", 1),
                        tuple("BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 2),
                        tuple("BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", 3),
                        tuple("BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", 4),
                        tuple("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", 1));
        List<String> productIds = placements.stream().map(BundleProduct::getProductId).toList();

        CatalogProduct spec = products.findByProductId("SPEC_IPHONE_17_BLUE").orElseThrow();
        assertThat(spec.getName()).isEqualTo("iPhone 17 Blue");
        assertThat(spec.getProductType()).isEqualTo(CatalogProductType.SPECIFICATION);
        assertThat(spec.getCreatedAt()).isNotNull();
        assertThat(products.findByProductIdIn(productIds))
                .extracting(CatalogProduct::getProductId, CatalogProduct::getProductType)
                .containsExactlyInAnyOrder(
                        tuple("SPEC_IPHONE_17_BLUE", CatalogProductType.SPECIFICATION),
                        tuple("PO_OTC_IPHONE_17", CatalogProductType.PAYMENT),
                        tuple("PO_12_IPHONE_17", CatalogProductType.PAYMENT),
                        tuple("PO_24_IPHONE_17", CatalogProductType.PAYMENT),
                        tuple("PO_36_IPHONE_17", CatalogProductType.PAYMENT),
                        tuple("PO_INS_MONTHLY_IP17", CatalogProductType.PAYMENT));

        Map<String, String> specSheet = attributes.findByProductIdIn(productIds).stream()
                .collect(Collectors.toMap(ProductAttribute::getName, ProductAttribute::getValue));
        assertThat(specSheet).containsExactlyInAnyOrderEntriesOf(Map.of(
                "RAM", "8 GB",
                "Storage", "256 GB",
                "imageUrl", "https://cdn.example/iphone17-blue.png"));

        List<ProductPrice> reloaded = prices.findByProductIdIn(productIds);
        assertThat(reloaded)
                .extracting(ProductPrice::getProductId, ProductPrice::getChargeId, ProductPrice::getKind,
                        ProductPrice::getChargeType, ProductPrice::getPeriod, ProductPrice::getPeriodLength,
                        ProductPrice::getPaymentCount, ProductPrice::getUsageUnit, ProductPrice::getAmount,
                        ProductPrice::getCurrency, ProductPrice::getValidFrom, ProductPrice::getValidTo,
                        ProductPrice::getCreatedBy)
                .containsExactlyInAnyOrder(
                        tuple("PO_OTC_IPHONE_17", "CHG_OTC_IPHONE_17", PriceKind.REGULAR, ChargeType.ONE_TIME, null,
                                null, null, null, new BigDecimal("79900.00"), "INR", JAN_1, null, "test"),
                        tuple("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, ChargeType.RECURRING,
                                ChargePeriod.MONTH, 1, 12, null, new BigDecimal("7000.00"), "INR", JAN_1, null, "test"),
                        tuple("PO_24_IPHONE_17", "CHG_24_IPHONE_17", PriceKind.REGULAR, ChargeType.RECURRING,
                                ChargePeriod.MONTH, 1, 24, null, new BigDecimal("3700.00"), "INR", JAN_1, null, "test"),
                        tuple("PO_36_IPHONE_17", "CHG_36_IPHONE_17", PriceKind.REGULAR, ChargeType.RECURRING,
                                ChargePeriod.MONTH, 1, 36, null, new BigDecimal("2600.00"), "INR", JAN_1, null, "test"),
                        tuple("PO_INS_MONTHLY_IP17", "CHG_INS_MONTHLY_IP17", PriceKind.REGULAR, ChargeType.RECURRING,
                                ChargePeriod.MONTH, 1, null, null, new BigDecimal("299.00"), "INR", JAN_1, null,
                                "test"));
        assertThat(reloaded).allSatisfy(p -> {
            assertThat(p.getId()).isNotNull();
            assertThat(p.getCreatedAt()).isNotNull();
        });
        assertThat(jdbc.queryForList("SELECT DISTINCT charge_type FROM product_price", String.class))
                .containsExactlyInAnyOrder("ONE_TIME", "RECURRING");
        assertThat(jdbc.queryForList("SELECT DISTINCT price_kind FROM product_price", String.class))
                .containsExactly("REGULAR");

        // Every row got a database-generated id from its table's 7-8 digit range.
        List<Long> ids = new ArrayList<>();
        ids.add(releases.findByReleaseId(R1).orElseThrow().getId());
        ids.add(pkg.getId());
        bundles.findAll().forEach(b -> ids.add(b.getId()));
        products.findAll().forEach(p -> ids.add(p.getId()));
        packageBundles.findAll().forEach(pb -> ids.add(pb.getId()));
        placements.forEach(bp -> ids.add(bp.getId()));
        attributes.findAll().forEach(a -> ids.add(a.getId()));
        reloaded.forEach(p -> ids.add(p.getId()));
        assertThat(ids).hasSize(1 + 1 + 3 + 6 + 3 + 6 + 3 + 5)
                .allSatisfy(id -> assertThat(id).isBetween(1_000_000L, 99_999_999L));
    }

    @Test
    void savesAndReloadsANestedBundleWithItsParent() {
        packages.save(new CatalogPackage("PKG_EXAMPLE", 1, "Example", true, SubscriptionType.DEVICE, R1));
        bundles.saveAll(List.of(
                new CatalogBundle("BND_PROTECTION", "Protection", BundleType.SERVICE, R1),
                new CatalogBundle("BND_DEVICE_INSURANCE", "Device insurance", BundleType.SERVICE, R1),
                new CatalogBundle("BND_PAYMENT_OPTIONS", "Payment options", BundleType.PAYMENT, R1)));
        packageBundles.saveAll(List.of(
                new PackageBundle("PKG_EXAMPLE", R1, "BND_PROTECTION", null, 1, null, 1),
                new PackageBundle("PKG_EXAMPLE", R1, "BND_PAYMENT_OPTIONS", null, 1, 1, 2)));
        packageBundles.save(
                new PackageBundle("PKG_EXAMPLE", R1, "BND_DEVICE_INSURANCE", "BND_PROTECTION", 1, 1, 1));
        products.saveAll(List.of(
                new CatalogProduct("SRV_SCREEN_REPLACEMENT", "Screen replacement", CatalogProductType.SERVICE, R1),
                new CatalogProduct("PO_INS_MONTHLY", "Monthly insurance", CatalogProductType.PAYMENT, R1)));
        bundleProducts.saveAll(List.of(
                new BundleProduct("PKG_EXAMPLE", R1, "BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", 2),
                new BundleProduct("PKG_EXAMPLE", R1, "BND_DEVICE_INSURANCE", "PO_INS_MONTHLY", 1)));
        // A closed price version followed by the open-ended current one.
        prices.saveAll(List.of(
                monthly("PO_INS_MONTHLY", "CHG_INS_MONTHLY", PriceKind.REGULAR, "349.50", null, JAN_1, JAN_15_10H),
                monthly("PO_INS_MONTHLY", "CHG_INS_MONTHLY", PriceKind.REGULAR, "299.00", null, JAN_15_10H, null)));

        assertThat(packageBundles.findByPackageIdAndReleaseId("PKG_EXAMPLE", R1))
                .extracting(PackageBundle::getBundleId, PackageBundle::getParentBundleId,
                        PackageBundle::getMinSelect, PackageBundle::getMaxSelect, PackageBundle::getDisplayOrder)
                .containsExactlyInAnyOrder(
                        tuple("BND_PROTECTION", null, 1, null, 1),
                        tuple("BND_DEVICE_INSURANCE", "BND_PROTECTION", 1, 1, 1),
                        tuple("BND_PAYMENT_OPTIONS", null, 1, 1, 2));
        assertThat(bundleProducts.findByPackageIdAndReleaseId("PKG_EXAMPLE", R1))
                .extracting(BundleProduct::getBundleId, BundleProduct::getProductId, BundleProduct::getDisplayOrder)
                .containsExactlyInAnyOrder(
                        tuple("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", 2),
                        tuple("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY", 1));
        assertThat(prices.findByProductIdIn(List.of("PO_INS_MONTHLY")))
                .extracting(ProductPrice::getAmount, ProductPrice::getPaymentCount, ProductPrice::getValidFrom,
                        ProductPrice::getValidTo)
                .containsExactlyInAnyOrder(
                        tuple(new BigDecimal("349.50"), null, JAN_1, JAN_15_10H),
                        tuple(new BigDecimal("299.00"), null, JAN_15_10H, null));
    }

    @Test
    void aProductPlacementKeepsItsSelectionThroughTheRepository() {
        packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 1, "iPhone 17 Blue", true, SubscriptionType.DEVICE, R1));
        bundles.saveAll(List.of(
                new CatalogBundle("BND_IPHONE_17_BLUE_SPEC", "iPhone 17 Blue", BundleType.SPECIFICATION, R1),
                new CatalogBundle("BND_PAYMENT_OPTIONS", "Payment options", BundleType.PAYMENT, R1)));
        packageBundles.saveAll(List.of(
                new PackageBundle("PKG_IPHONE_17_BLUE", R1, "BND_IPHONE_17_BLUE_SPEC", null, 1, 1, 1),
                new PackageBundle("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", null, 1, 1, 2)));
        products.saveAll(List.of(
                new CatalogProduct("SPEC_IPHONE_17_BLUE", "iPhone 17 Blue", CatalogProductType.SPECIFICATION, R1),
                new CatalogProduct("PO_OTC_IPHONE_17", "One-time payment", CatalogProductType.PAYMENT, R1),
                new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1)));
        bundleProducts.saveAll(List.of(
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_IPHONE_17_BLUE_SPEC", "SPEC_IPHONE_17_BLUE", 1,
                        ProductSelection.MANDATORY),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", 1,
                        ProductSelection.DEFAULT),
                new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 2)));

        assertThat(bundleProducts.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", R1))
                .extracting(BundleProduct::getProductId, BundleProduct::getSelection)
                .containsExactlyInAnyOrder(
                        tuple("SPEC_IPHONE_17_BLUE", ProductSelection.MANDATORY),
                        tuple("PO_OTC_IPHONE_17", ProductSelection.DEFAULT),
                        tuple("PO_12_IPHONE_17", ProductSelection.OPTIONAL));
        assertThat(jdbc.queryForList(
                "SELECT selection FROM bundle_product ORDER BY bundle_id, display_order", String.class))
                .containsExactly("MANDATORY", "DEFAULT", "OPTIONAL");
    }

    @Test
    void savingABundleProductForABundleThePackageDoesNotHaveIsRejectedByS3() {
        packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 1, "iPhone 17 Blue", true, SubscriptionType.DEVICE, R1));
        bundles.save(new CatalogBundle("BND_PAYMENT_OPTIONS", "Payment options", BundleType.PAYMENT, R1));
        products.save(new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1));

        assertRejected(() -> bundleProducts.save(
                        new BundleProduct("PKG_IPHONE_17_BLUE", R1, "BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 1)),
                FOREIGN_KEY_VIOLATION, "fk_bundle_product_package_bundle");
    }

    @Test
    void savingANestedBundleWhoseParentIsInAnotherPackageIsRejectedByS3() {
        packages.saveAll(List.of(
                new CatalogPackage("PKG_FIRST", 1, "First", true, SubscriptionType.DEVICE, R1), new CatalogPackage("PKG_SECOND", 1, "Second", true, SubscriptionType.DEVICE, R1)));
        bundles.saveAll(List.of(
                new CatalogBundle("BND_PROTECTION", "Protection", BundleType.SERVICE, R1),
                new CatalogBundle("BND_DEVICE_INSURANCE", "Device insurance", BundleType.SERVICE, R1)));
        packageBundles.save(new PackageBundle("PKG_FIRST", R1, "BND_PROTECTION", null, 1, null, 1));

        assertRejected(() -> packageBundles.save(
                        new PackageBundle("PKG_SECOND", R1, "BND_DEVICE_INSURANCE", "BND_PROTECTION", 1, 1, 1)),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_parent");
    }

    @Test
    void savingAnOverlappingPriceVersionIsRejected() {
        products.save(new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1));
        prices.save(monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, "7000.00", 12, JAN_1, null));

        assertRejected(() -> prices.save(
                        monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, "6300.00", 12, JAN_15_10H,
                                JAN_20)),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    /** Section 9: the SALE covering an instant wins, else the REGULAR version covering it, else none. */
    @Test
    void priceInEffectIsTheSaleCoveringTheInstantElseTheRegularPrice() {
        products.save(new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1));
        prices.saveAll(List.of(
                monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, "7000.00", 12, JAN_1, null),
                monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.SALE, "6300.00", 12, JAN_15_10H, JAN_20)));

        assertThat(prices.findInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_1.minusSeconds(1))).isEmpty();
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_1)).isEqualByComparingTo("7000.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_15_10H.minusNanos(1_000)))
                .isEqualByComparingTo("7000.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_15_10H)).isEqualByComparingTo("6300.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_20.minusNanos(1_000)))
                .isEqualByComparingTo("6300.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_20)).isEqualByComparingTo("7000.00");
        assertThat(prices.findInEffect("PO_OTHER", "CHG_12_IPHONE_17", JAN_20)).isEmpty();
    }

    /** Section 9: each charge of a product is versioned on its own, so each has its own price in effect. */
    @Test
    void priceInEffectIsPerChargeOfTheProduct() {
        products.save(new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1));
        prices.saveAll(List.of(
                monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.REGULAR, "7000.00", 12, JAN_1, null),
                monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.SALE, "6300.00", 12, JAN_15_10H, JAN_20),
                new ProductPrice("PO_12_IPHONE_17", "CHG_ACTIVATION", PriceKind.REGULAR, ChargeType.ONE_TIME, null,
                        null, null, null, new BigDecimal("499.00"), "INR", JAN_1, null, "test"),
                new ProductPrice("PO_12_IPHONE_17", "CHG_DATA", PriceKind.REGULAR, ChargeType.USAGE, null, null,
                        null, UsageUnit.GB, new BigDecimal("10.00"), "INR", JAN_1, null, "test")));

        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_15_10H)).isEqualByComparingTo("6300.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_ACTIVATION", JAN_15_10H)).isEqualByComparingTo("499.00");
        ProductPrice data = prices.findInEffect("PO_12_IPHONE_17", "CHG_DATA", JAN_15_10H).orElseThrow();
        assertThat(data.getAmount()).isEqualByComparingTo("10.00");
        assertThat(data.getUsageUnit()).isEqualTo(UsageUnit.GB);
        assertThat(prices.findInEffect("PO_12_IPHONE_17", "CHG_OTHER", JAN_15_10H)).isEmpty();
    }

    @Test
    void priceInEffectIsTheSaleEvenWithoutARegularPrice() {
        products.save(new CatalogProduct("PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT, R1));
        prices.save(monthly("PO_12_IPHONE_17", "CHG_12_IPHONE_17", PriceKind.SALE, "6300.00", 12, JAN_15_10H, JAN_20));

        assertThat(amountInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_15_10H)).isEqualByComparingTo("6300.00");
        assertThat(prices.findInEffect("PO_12_IPHONE_17", "CHG_12_IPHONE_17", JAN_20)).isEmpty();
    }

    @Test
    void savesAndReloadsAReleaseAndAPackageVersionWithItsReleaseColumns() {
        releases.save(new Release("1.1", 1, "iphone-17-v2.xlsx", "test"));
        packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 2, "iPhone 17 Blue", false, SubscriptionType.MOBILE_DATA,
                "1.1"));

        Release release = releases.findByReleaseId("1.1").orElseThrow();
        assertThat(release.getReleaseNumber()).isEqualTo(1);
        assertThat(release.getStatus()).isEqualTo(ReleaseStatus.DRAFT);
        assertThat(release.getFileName()).isEqualTo("iphone-17-v2.xlsx");
        assertThat(release.getCreatedBy()).isEqualTo("test");
        assertThat(release.getCreatedAt()).isNotNull();
        assertThat(release.getRolledOutAt()).isNull();
        assertThat(release.getCancelledAt()).isNull();
        assertThat(release.getId()).isBetween(1_000_000L, 99_999_999L);

        // Nothing sets the dates yet (rollout is step 6), so they are written with plain SQL.
        jdbc.update("UPDATE package SET start_date = ?, end_date = ?", Timestamp.from(JAN_1), Timestamp.from(JAN_20));

        CatalogPackage version = packages.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", "1.1").orElseThrow();
        assertThat(version.getVersion()).isEqualTo(2);
        assertThat(version.getName()).isEqualTo("iPhone 17 Blue");
        assertThat(version.isInSales()).isFalse();
        assertThat(version.getSubscriptionType()).isEqualTo(SubscriptionType.MOBILE_DATA);
        assertThat(version.getReleaseId()).isEqualTo("1.1");
        assertThat(version.getStartDate()).isEqualTo(JAN_1);
        assertThat(version.getEndDate()).isEqualTo(JAN_20);
    }

    @Test
    void savingASecondRowForOnePackageVersionIsRejectedInsteadOfOverwritingIt() {
        releases.save(new Release("1.1", 1, "release-1.1.xlsx", "test"));
        packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 1, "iPhone 17 Blue", true, SubscriptionType.DEVICE, R1));

        assertRejected(() -> packages.save(new CatalogPackage("PKG_IPHONE_17_BLUE", 1, "Mistyped duplicate", true, SubscriptionType.DEVICE, "1.1")),
                UNIQUE_VIOLATION, "uq_package_version");
        assertThat(packages.findByPackageIdAndReleaseId("PKG_IPHONE_17_BLUE", R1).orElseThrow().getName())
                .isEqualTo("iPhone 17 Blue");
    }

    @Test
    void savingANewAttributeUnderAnExistingNameIsRejectedInsteadOfOverwritingIt() {
        products.save(
                new CatalogProduct("SPEC_IPHONE_17_BLUE", "iPhone 17 Blue", CatalogProductType.SPECIFICATION, R1));
        attributes.save(new ProductAttribute("SPEC_IPHONE_17_BLUE", "RAM", "8 GB", R1));

        assertRejected(() -> attributes.save(new ProductAttribute("SPEC_IPHONE_17_BLUE", "RAM", "16 GB", R1)),
                UNIQUE_VIOLATION, "uq_product_attribute");
        assertThat(attributes.findByProductIdIn(List.of("SPEC_IPHONE_17_BLUE")))
                .extracting(ProductAttribute::getValue)
                .containsExactly("8 GB");
    }

    private BigDecimal amountInEffect(String productId, String chargeId, Instant at) {
        return prices.findInEffect(productId, chargeId, at).orElseThrow().getAmount();
    }

    /** A version of a RECURRING charge paid every month in INR; {@code paymentCount} null = no fixed end. */
    private static ProductPrice monthly(String productId, String chargeId, PriceKind kind, String amount,
            Integer paymentCount, Instant validFrom, Instant validTo) {
        return new ProductPrice(productId, chargeId, kind, ChargeType.RECURRING, ChargePeriod.MONTH, 1, paymentCount,
                null, new BigDecimal(amount), "INR", validFrom, validTo, "test");
    }

    private void assertRejected(ThrowingCallable save, String sqlState, String constraint) {
        assertThatThrownBy(save)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(sqlState);
                    ServerErrorMessage server = e.getServerErrorMessage();
                    assertThat(server).isNotNull();
                    assertThat(server.getConstraint()).isEqualTo(constraint);
                });
    }
}
