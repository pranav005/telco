package com.catalog_service.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Schema tests for V4__catalog_packages.sql (docs/catalog-redesign.md, section 5). Rows are
 * written with plain SQL, independent of the entities, and every rejection is checked against the
 * SQLState and the name of the constraint that must fire.
 */
@SpringBootTest
@Testcontainers
class CatalogPackagesMigrationIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String CHECK_VIOLATION = "23514";
    private static final String EXCLUSION_VIOLATION = "23P01";
    private static final String SEQUENCE_LIMIT_EXCEEDED = "2200H";
    private static final String NOT_NULL_VIOLATION = "23502";

    private static final OffsetDateTime JAN_1 = OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN_15_10H = OffsetDateTime.of(2027, 1, 15, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN_20 = OffsetDateTime.of(2027, 1, 20, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime FEB_1 = OffsetDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    /** The release every helper writes to unless a test names another; inserted before each test. */
    private static final String R1 = "1.0";
    private static final String R2 = "1.1";
    private static final String R3 = "1.2";
    private static final String PKG = "PKG_IPHONE_17_BLUE";

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyCatalogTablesAndInsertTheFirstRelease() {
        jdbc.execute("""
                TRUNCATE product_price, product_attribute, bundle_product, package_bundle,
                         product, bundle, package, release RESTART IDENTITY
                """);
        insertRelease(R1, 0);
    }

    @Test
    void flywayCreatesTheEightCatalogTablesAndKeepsTheOldProductsTable() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '4' AND success", Integer.class);
        assertThat(applied).isEqualTo(1);

        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'
                """, String.class);
        assertThat(tables).contains("release", "package", "bundle", "product", "package_bundle",
                "bundle_product", "product_attribute", "product_price", "products");
    }

    @Test
    void acceptsTheIphoneExampleFlatTree() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, spec, null, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, 1, 1, 2);
        insertPackageBundle(pkg, insurance, null, 0, 1, 3);

        String specProduct = insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");
        insertBundleProduct(pkg, spec, specProduct, 1);
        insertAttribute(specProduct, "RAM", "8 GB");
        insertAttribute(specProduct, "Storage", "256 GB");
        insertAttribute(specProduct, "imageUrl", "https://cdn.example/iphone17-blue.png");

        String otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        String po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        String po36 = insertProduct("PO_36_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, otc, 1);
        insertBundleProduct(pkg, payment, po12, 2);
        insertBundleProduct(pkg, payment, po24, 3);
        insertBundleProduct(pkg, payment, po36, 4);
        insertPrice(otc, "CHG_OTC_IPHONE_17", "REGULAR", "ONE_TIME", null, null, null, null, "79900.00", JAN_1, null);
        insertPrice(po12, "CHG_12_IPHONE_17", "REGULAR", "RECURRING", "MONTH", 1, 12, null, "7000.00", JAN_1, null);
        insertPrice(po24, "CHG_24_IPHONE_17", "REGULAR", "RECURRING", "MONTH", 1, 24, null, "3700.00", JAN_1, null);
        insertPrice(po36, "CHG_36_IPHONE_17", "REGULAR", "RECURRING", "MONTH", 1, 36, null, "2600.00", JAN_1, null);

        String ins = insertProduct("PO_INS_MONTHLY_IP17", "PAYMENT");
        insertBundleProduct(pkg, insurance, ins, 1);
        insertPrice(ins, "CHG_INS_MONTHLY", "REGULAR", "RECURRING", "MONTH", 1, null, null, "299.00", JAN_1, null);

        assertThat(count("package_bundle WHERE package_id = ? AND parent_bundle_id IS NULL", pkg)).isEqualTo(3);
        assertThat(count("bundle_product WHERE package_id = ?", pkg)).isEqualTo(6);
        assertThat(count("product_attribute WHERE product_id = ?", specProduct)).isEqualTo(3);
        assertThat(count("product_price WHERE valid_to IS NULL", null)).isEqualTo(5);
    }

    @Test
    void acceptsANestedBundleWhoseChildrenRestartDisplayOrder() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, protection, null, 0, null, 1);
        insertPackageBundle(pkg, insurance, protection, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, 1, 1, 2);

        String screen = insertProduct("SRV_SCREEN_REPLACEMENT", "SERVICE");
        String ins = insertProduct("PO_INS_MONTHLY", "PAYMENT");
        insertBundleProduct(pkg, protection, screen, 2);
        insertBundleProduct(pkg, insurance, ins, 1);

        String parent = jdbc.queryForObject(
                "SELECT parent_bundle_id FROM package_bundle WHERE package_id = ? AND bundle_id = ?",
                String.class, pkg, insurance);
        assertThat(parent).isEqualTo(protection);
    }

    @Test
    void acceptsABundleSharedByTwoPackages() {
        String first = insertPackage("PKG_FIRST");
        String second = insertPackage("PKG_SECOND");
        String shared = insertBundle("BND_SHARED", "SERVICE");
        insertPackageBundle(first, shared, null, 0, null, 1);
        insertPackageBundle(second, shared, null, 1, 1, 1);

        assertThat(count("package_bundle WHERE bundle_id = ?", shared)).isEqualTo(2);
    }

    @Test
    void acceptsBackToBackPriceVersionsOfEachKindWhereOneEndsWhenTheNextStarts() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, JAN_15_10H);
        insertMonthlyPrice(po12, "REGULAR", "7500.00", JAN_15_10H, null);
        insertMonthlyPrice(po12, "SALE", "6300.00", JAN_1, JAN_15_10H);
        insertMonthlyPrice(po12, "SALE", "6000.00", JAN_15_10H, JAN_20);

        assertThat(count("product_price WHERE product_id = ?", po12)).isEqualTo(4);
    }

    @Test
    void rejectsTwoOverlappingRegularPricesForOneCharge() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, null);

        assertRejected(() -> insertMonthlyPrice(po12, "REGULAR", "6300.00", JAN_15_10H, JAN_20),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    @Test
    void acceptsOverlappingRegularPricesOfTwoChargesOfOneProduct() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, null);
        insertPrice(po12, "CHG_ACTIVATION", "REGULAR", "ONE_TIME", null, null, null, null, "499.00", JAN_1, null);
        insertPrice(po12, "CHG_DATA", "REGULAR", "USAGE", null, null, null, "GB", "10.00", JAN_15_10H, null);

        assertThat(jdbc.queryForList(
                "SELECT charge_id FROM product_price WHERE product_id = ? AND valid_to IS NULL", String.class, po12))
                .containsExactlyInAnyOrder("CHG_MAIN", "CHG_ACTIVATION", "CHG_DATA");
    }

    @Test
    void acceptsTheSameChargeIdOnTwoProductsWithOverlappingPrices() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        String po12Black = insertProduct("PO_12_IPHONE_17_BLACK", "PAYMENT");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, null);
        insertMonthlyPrice(po12Black, "REGULAR", "7000.00", JAN_1, null);

        assertThat(count("product_price WHERE charge_id = ?", "CHG_MAIN")).isEqualTo(2);
    }

    @Test
    void rejectsTwoOverlappingSalesForOneCharge() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertMonthlyPrice(po12, "SALE", "6300.00", JAN_1, JAN_20);

        assertRejected(() -> insertMonthlyPrice(po12, "SALE", "6000.00", JAN_15_10H, FEB_1),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    @Test
    void acceptsASaleOverlappingARegularPriceOfTheSameCharge() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, null);
        insertMonthlyPrice(po12, "SALE", "6300.00", JAN_15_10H, JAN_20);

        assertThat(jdbc.queryForList(
                "SELECT price_kind FROM product_price WHERE product_id = ? ORDER BY valid_from", String.class, po12))
                .containsExactly("REGULAR", "SALE");
        // The regular price is still open-ended: the sale did not touch it.
        assertThat(count("product_price WHERE price_kind = 'REGULAR' AND valid_to IS NULL", null)).isOne();
    }

    @Test
    void rejectsASaleWithoutAnEnd() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertMonthlyPrice(po12, "SALE", "6300.00", JAN_15_10H, null),
                CHECK_VIOLATION, "chk_product_price_sale_has_end");
    }

    @Test
    void rejectsAnUnknownPriceKind() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertMonthlyPrice(po12, "PROMO", "6300.00", JAN_15_10H, JAN_20),
                CHECK_VIOLATION, "chk_product_price_kind");
    }

    @Test
    void rejectsAPriceWithoutAKind() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO product_price (product_id, charge_id, charge_type, amount, currency, valid_from, created_by)
                VALUES (?, 'CHG_MAIN', 'ONE_TIME', 7000.00, 'INR', ?, 'test')
                """, po12, JAN_1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo("price_kind");
                });
    }

    @Test
    void rejectsS3ProductInTwoBundlesOfOnePackageVersion() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        insertPackageBundle(pkg, insurance, null, 0, 1, 2);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);

        assertRejected(() -> insertBundleProduct(pkg, insurance, po12, 1),
                UNIQUE_VIOLATION, "uq_bundle_product_package_product");
    }

    @Test
    void rejectsS3ParentBundleThatBelongsToAnotherPackage() {
        String first = insertPackage("PKG_FIRST");
        String second = insertPackage("PKG_SECOND");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(first, protection, null, 0, null, 1);

        assertRejected(() -> insertPackageBundle(second, insurance, protection, 1, 1, 1),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_parent");
    }

    @Test
    void rejectsS3MaxSelectBelowMinSelect() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, 2, 1, 1),
                CHECK_VIOLATION, "chk_package_bundle_max_select");
    }

    @Test
    void rejectsS3NegativeMinSelect() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, -1, null, 1),
                CHECK_VIOLATION, "chk_package_bundle_min_select");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongTopLevelBundles() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, spec, null, 1, 1, 1);

        // Both parents are null, so only NULLS NOT DISTINCT makes these two rows collide.
        assertRejected(() -> insertPackageBundle(pkg, payment, null, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongNestedSiblings() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        String repair = insertBundle("BND_REPAIR", "SERVICE");
        insertPackageBundle(pkg, protection, null, 0, null, 1);
        insertPackageBundle(pkg, insurance, protection, 1, 1, 1);

        assertRejected(() -> insertPackageBundle(pkg, repair, protection, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3BundleThatAppearsTwiceInOnePackageVersion() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, protection, null, 0, null, 1);
        insertPackageBundle(pkg, insurance, null, 0, 1, 2);

        assertRejected(() -> insertPackageBundle(pkg, insurance, protection, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle");
    }

    @Test
    void rejectsS3ParentBundleInAnotherVersionOfThePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);
        insertPackageVersion(PKG, 2, R2, null, null);
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(R1, PKG, protection, null, 0, null, 1);

        assertRejected(() -> insertPackageBundle(R2, PKG, insurance, protection, 1, 1, 1),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_parent");
    }

    @Test
    void rejectsS3ProductInABundleOfAnotherVersionOfThePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);
        insertPackageVersion(PKG, 2, R2, null, null);
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPackageBundle(R1, PKG, payment, null, 1, 1, 1);

        assertRejected(() -> insertBundleProduct(R2, PKG, payment, po12, 1),
                FOREIGN_KEY_VIOLATION, "fk_bundle_product_package_bundle");
    }

    @Test
    void rejectsATreeRowForAVersionThePackageDoesNotHave() {
        insertRelease(R2, 1);
        insertPackage(PKG);
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(R2, PKG, payment, null, 1, 1, 1),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_package");
    }

    // Every key of the tree includes release_id, so the same tree can be repeated in a new version.
    @Test
    void acceptsTheSameTreeInTwoVersionsOfOnePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);
        insertPackageVersion(PKG, 2, R2, null, null);
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        String ins = insertProduct("PO_INS_MONTHLY", "PAYMENT");
        for (String release : List.of(R1, R2)) {
            insertPackageBundle(release, PKG, protection, null, 0, null, 1);
            insertPackageBundle(release, PKG, insurance, protection, 1, 1, 1);
            insertBundleProduct(release, PKG, insurance, ins, 1);
        }

        assertThat(count("package_bundle WHERE package_id = ?", PKG)).isEqualTo(4);
        assertThat(count("bundle_product WHERE package_id = ?", PKG)).isEqualTo(2);
    }

    @Test
    void rejectsABundleThatIsItsOwnParent() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");

        assertRejected(() -> insertPackageBundle(pkg, protection, protection, 1, null, 1),
                CHECK_VIOLATION, "chk_package_bundle_not_own_parent");
    }

    @Test
    void rejectsS3ProductInABundleThePackageDoesNotHave() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertBundleProduct(pkg, payment, po12, 1),
                FOREIGN_KEY_VIOLATION, "fk_bundle_product_package_bundle");
    }

    @Test
    void rejectsDuplicateProductDisplayOrderWithinOneBundle() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        String po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);

        assertRejected(() -> insertBundleProduct(pkg, payment, po24, 1),
                UNIQUE_VIOLATION, "uq_bundle_product_display_order");
    }

    @Test
    void aProductPlacementIsOptionalUnlessItsSelectionIsGiven() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        String po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        String po36 = insertProduct("PO_36_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);
        jdbc.update("""
                INSERT INTO bundle_product (package_id, release_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, ?, 2, 'DEFAULT'), (?, ?, ?, ?, 3, 'MANDATORY')
                """, pkg, R1, payment, po24, pkg, R1, payment, po36);

        assertThat(jdbc.queryForList(
                "SELECT selection FROM bundle_product WHERE package_id = ? ORDER BY display_order", String.class, pkg))
                .containsExactly("OPTIONAL", "DEFAULT", "MANDATORY");
    }

    @Test
    void rejectsAnUnknownProductSelection() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> jdbc.update("""
                INSERT INTO bundle_product (package_id, release_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, ?, 1, 'PRESELECTED')
                """, pkg, R1, payment, po12), CHECK_VIOLATION, "chk_bundle_product_selection");
    }

    @Test
    void rejectsAProductPlacementWithoutASelection() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO bundle_product (package_id, release_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, ?, 1, NULL)
                """, pkg, R1, payment, po12))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo("selection");
                });
    }

    @Test
    void acceptsTheChargesOfTheChargeTable() {
        String po = insertProduct("PO_EXAMPLE", "PAYMENT");
        insertPrice(po, "CHG_OTC", "REGULAR", "ONE_TIME", null, null, null, null, "79900.00", JAN_1, null);
        insertPrice(po, "CHG_12", "REGULAR", "RECURRING", "MONTH", 1, 12, null, "7000.00", JAN_1, null);
        insertPrice(po, "CHG_INS", "REGULAR", "RECURRING", "MONTH", 1, null, null, "299.00", JAN_1, null);
        insertPrice(po, "CHG_28_DAYS", "REGULAR", "RECURRING", "DAY", 28, null, null, "399.00", JAN_1, null);
        insertPrice(po, "CHG_DATA", "REGULAR", "USAGE", null, null, null, "GB", "10.00", JAN_1, null);

        assertThat(count("product_price WHERE product_id = ?", po)).isEqualTo(5);
    }

    @Test
    void rejectsAnUnknownChargeType() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "MONTHLY", null, null, null, null, "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_charge_type");
    }

    @Test
    void rejectsAnUnknownPeriod() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", "HOUR", 1, 12, null, "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_period");
    }

    @Test
    void rejectsAnUnknownUsageUnit() {
        String po = insertProduct("PO_DATA", "PAYMENT");

        assertRejected(() -> insertPrice(po, "CHG_DATA", "REGULAR", "USAGE", null, null, null, "KB", "10.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_usage_unit");
    }

    @Test
    void rejectsARecurringPriceWithoutAPeriod() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", null, 1, 12, null, "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_recurring_has_period");
    }

    @Test
    void rejectsARecurringPriceWithoutAPeriodLength() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", "MONTH", null, 12, null,
                "7000.00", JAN_1, null), CHECK_VIOLATION, "chk_product_price_recurring_has_period");
    }

    @Test
    void rejectsAOneTimePriceWithAPeriod() {
        String otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(otc, "CHG_OTC", "REGULAR", "ONE_TIME", "MONTH", null, null, null,
                "79900.00", JAN_1, null), CHECK_VIOLATION, "chk_product_price_only_recurring_has_period");
    }

    @Test
    void rejectsAUsagePriceWithAPeriodLength() {
        String po = insertProduct("PO_DATA", "PAYMENT");

        assertRejected(() -> insertPrice(po, "CHG_DATA", "REGULAR", "USAGE", null, 1, null, "GB", "10.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_only_recurring_has_period");
    }

    @Test
    void rejectsAPaymentCountOnAOneTimePrice() {
        String otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(otc, "CHG_OTC", "REGULAR", "ONE_TIME", null, null, 12, null, "79900.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_only_recurring_has_period");
    }

    @Test
    void rejectsAUsagePriceWithoutAUsageUnit() {
        String po = insertProduct("PO_DATA", "PAYMENT");

        assertRejected(() -> insertPrice(po, "CHG_DATA", "REGULAR", "USAGE", null, null, null, null, "10.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_usage_has_unit");
    }

    @Test
    void rejectsAUsageUnitOnARecurringPrice() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", "MONTH", 1, 12, "GB", "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_usage_has_unit");
    }

    @Test
    void rejectsAUsageUnitOnAOneTimePrice() {
        String otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(otc, "CHG_OTC", "REGULAR", "ONE_TIME", null, null, null, "EVENT",
                "79900.00", JAN_1, null), CHECK_VIOLATION, "chk_product_price_usage_has_unit");
    }

    @Test
    void rejectsPeriodLengthZero() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", "MONTH", 0, 12, null, "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_period_length");
    }

    @Test
    void rejectsPaymentCountZero() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "CHG_MAIN", "REGULAR", "RECURRING", "MONTH", 1, 0, null, "7000.00",
                JAN_1, null), CHECK_VIOLATION, "chk_product_price_payment_count");
    }

    @Test
    void rejectsAPriceWithoutAChargeId() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertThatThrownBy(() -> insertPrice(po12, null, "REGULAR", "RECURRING", "MONTH", 1, 12, null, "7000.00",
                JAN_1, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo("charge_id");
                });
    }

    @Test
    void rejectsAPriceThatEndsBeforeItStarts() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_20, JAN_1),
                CHECK_VIOLATION, "chk_product_price_validity");
    }

    @Test
    void rejectsDuplicateAttributeNameOnOneProduct() {
        String spec = insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");
        insertAttribute(spec, "RAM", "8 GB");

        assertRejected(() -> insertAttribute(spec, "RAM", "16 GB"),
                UNIQUE_VIOLATION, "uq_product_attribute");
    }

    @Test
    void rejectsTwoLiveVersionsOfOnePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);

        assertRejected(() -> insertPackageVersion(PKG, 2, R2, JAN_20, null),
                UNIQUE_VIOLATION, "uq_package_live_version");
    }

    @Test
    void rejectsTwoOpenVersionsOfOnePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, null, null);

        assertRejected(() -> insertPackageVersion(PKG, 2, R2, null, null),
                UNIQUE_VIOLATION, "uq_package_open_version");
    }

    @Test
    void acceptsALiveAndAnOpenVersionOfOnePackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);
        insertPackageVersion(PKG, 2, R2, null, null);

        assertThat(count("package WHERE package_id = ?", PKG)).isEqualTo(2);
    }

    @Test
    void acceptsEndedVersionsNextToTheLiveVersionOfOnePackage() {
        insertRelease(R2, 1);
        insertRelease(R3, 2);
        insertPackageVersion(PKG, 1, R1, JAN_1, JAN_15_10H);
        insertPackageVersion(PKG, 2, R2, JAN_15_10H, JAN_20);
        insertPackageVersion(PKG, 3, R3, JAN_20, null);

        assertThat(count("package WHERE package_id = ?", PKG)).isEqualTo(3);
    }

    @Test
    void rejectsTwoRowsForOneVersionOfAPackage() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, JAN_20);

        assertRejected(() -> insertPackageVersion(PKG, 1, R2, null, null), UNIQUE_VIOLATION, "uq_package_version");
    }

    @Test
    void rejectsTwoVersionsOfOnePackageInOneRelease() {
        insertPackageVersion(PKG, 1, R1, JAN_1, JAN_20);

        assertRejected(() -> insertPackageVersion(PKG, 2, R1, null, null), UNIQUE_VIOLATION, "uq_package_release");
    }

    @Test
    void rejectsAnUnknownSubscriptionType() {
        assertRejected(() -> jdbc.update("""
                INSERT INTO package (package_id, version, name, in_sales, subscription_type, release_id)
                VALUES (?, 1, 'X', true, 'FIXED_LINE', ?)
                """, PKG, R1), CHECK_VIOLATION, "chk_package_subscription_type");
    }

    @Test
    void rejectsVersionZero() {
        assertRejected(() -> insertPackageVersion(PKG, 0, R1, null, null), CHECK_VIOLATION, "chk_package_version");
    }

    @Test
    void rejectsAPackageWhoseReleaseDoesNotExist() {
        assertRejected(() -> insertPackageVersion(PKG, 1, "9.9", null, null),
                FOREIGN_KEY_VIOLATION, "fk_package_release");
    }

    @Test
    void rejectsABundleWhoseReleaseDoesNotExist() {
        assertRejected(() -> jdbc.update(
                        "INSERT INTO bundle (bundle_id, name, bundle_type, release_id) VALUES (?, ?, ?, ?)",
                        "BND_PAYMENT_OPTIONS", "Payment options", "PAYMENT", "9.9"),
                FOREIGN_KEY_VIOLATION, "fk_bundle_release");
    }

    @Test
    void rejectsAProductWhoseReleaseDoesNotExist() {
        assertRejected(() -> jdbc.update(
                        "INSERT INTO product (product_id, name, product_type, release_id) VALUES (?, ?, ?, ?)",
                        "PO_12_IPHONE_17", "12 months", "PAYMENT", "9.9"),
                FOREIGN_KEY_VIOLATION, "fk_product_release");
    }

    @Test
    void rejectsAnAttributeWhoseReleaseDoesNotExist() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> jdbc.update(
                        "INSERT INTO product_attribute (product_id, name, value, release_id) VALUES (?, ?, ?, ?)",
                        po12, "Term", "12 months", "9.9"),
                FOREIGN_KEY_VIOLATION, "fk_product_attribute_release");
    }

    // Every table with release columns has the same CHECK, so it is broken once in each.
    @Test
    void rejectsAnEndDateBeforeTheStartDateInEveryTableWithReleaseColumns() {
        String pkg = insertPackage(PKG);
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPackageBundle(pkg, payment, null, 1, 1, 1);
        insertBundleProduct(pkg, payment, po12, 1);
        insertAttribute(po12, "Term", "12 months");

        for (String table : List.of("package", "bundle", "product", "package_bundle", "bundle_product",
                "product_attribute")) {
            assertRejected(() -> jdbc.update("UPDATE " + table + " SET start_date = ?, end_date = ?", JAN_20, JAN_1),
                    CHECK_VIOLATION, "chk_" + table + "_dates");
        }
    }

    // A draft re-upload or a cancel deletes a product (section 6); nothing of it may be left behind.
    @Test
    void deletingAProductDeletesItsAttributesAndPrices() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertAttribute(po12, "Term", "12 months");
        insertMonthlyPrice(po12, "REGULAR", "7000.00", JAN_1, null);

        jdbc.update("DELETE FROM product WHERE product_id = ?", po12);

        assertThat(count("product_attribute", null)).isZero();
        assertThat(count("product_price", null)).isZero();
    }

    // A cancel deletes its package versions (section 6); their tree rows go with them.
    @Test
    void deletingAPackageVersionDeletesItsTreeRowsAndKeepsTheOtherVersion() {
        insertRelease(R2, 1);
        insertPackageVersion(PKG, 1, R1, JAN_1, null);
        insertPackageVersion(PKG, 2, R2, null, null);
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        for (String release : List.of(R1, R2)) {
            insertPackageBundle(release, PKG, payment, null, 1, 1, 1);
            insertBundleProduct(release, PKG, payment, po12, 1);
        }

        jdbc.update("DELETE FROM package WHERE package_id = ? AND release_id = ?", PKG, R2);

        assertThat(jdbc.queryForList("SELECT release_id FROM package_bundle", String.class)).containsExactly(R1);
        assertThat(jdbc.queryForList("SELECT release_id FROM bundle_product", String.class)).containsExactly(R1);
    }

    @Test
    void rejectsADuplicateBundleId() {
        insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertBundle("BND_PAYMENT_OPTIONS", "SERVICE"), UNIQUE_VIOLATION, "uq_bundle_bundle_id");
    }

    @Test
    void rejectsADuplicateProductId() {
        insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertProduct("PO_12_IPHONE_17", "SERVICE"), UNIQUE_VIOLATION, "uq_product_product_id");
    }

    @Test
    void generatesSevenDigitIdsStartingAt1000000InEveryTable() {
        long release = jdbc.queryForObject("SELECT id FROM release WHERE release_id = ?", Long.class, R1);
        long pkg = jdbc.queryForObject("""
                INSERT INTO package (package_id, version, name, in_sales, subscription_type, release_id)
                VALUES ('PKG_A', 1, 'A', true, 'DEVICE', ?) RETURNING id
                """, Long.class, R1);
        long secondPkg = jdbc.queryForObject("""
                INSERT INTO package (package_id, version, name, in_sales, subscription_type, release_id)
                VALUES ('PKG_B', 1, 'B', true, 'DEVICE', ?) RETURNING id
                """, Long.class, R1);
        long bundle = jdbc.queryForObject("""
                INSERT INTO bundle (bundle_id, name, bundle_type, release_id) VALUES ('BND_A', 'A', 'PAYMENT', ?)
                RETURNING id
                """, Long.class, R1);
        long product = jdbc.queryForObject("""
                INSERT INTO product (product_id, name, product_type, release_id) VALUES ('PO_A', 'A', 'PAYMENT', ?)
                RETURNING id
                """, Long.class, R1);
        long packageBundle = jdbc.queryForObject("""
                INSERT INTO package_bundle
                    (package_id, release_id, bundle_id, parent_bundle_id, min_select, max_select, display_order)
                VALUES ('PKG_A', ?, 'BND_A', NULL, 1, 1, 1) RETURNING id
                """, Long.class, R1);
        long bundleProduct = jdbc.queryForObject("""
                INSERT INTO bundle_product (package_id, release_id, bundle_id, product_id, display_order)
                VALUES ('PKG_A', ?, 'BND_A', 'PO_A', 1) RETURNING id
                """, Long.class, R1);
        long attribute = jdbc.queryForObject("""
                INSERT INTO product_attribute (product_id, name, value, release_id) VALUES ('PO_A', 'RAM', '8 GB', ?)
                RETURNING id
                """, Long.class, R1);
        long price = jdbc.queryForObject("""
                INSERT INTO product_price
                    (product_id, charge_id, price_kind, charge_type, amount, currency, valid_from, created_by)
                VALUES ('PO_A', 'CHG_A', 'REGULAR', 'ONE_TIME', 100.00, 'INR', now(), 'test') RETURNING id
                """, Long.class);

        assertThat(List.of(release, pkg, bundle, product, packageBundle, bundleProduct, attribute, price))
                .containsOnly(1_000_000L);
        assertThat(String.valueOf(pkg)).hasSize(7);
        assertThat(secondPkg).isEqualTo(1_000_001L);
    }

    @Test
    void everyIdSequenceIsLimitedTo1000000Through99999999() {
        List<String> tables = List.of("release", "package", "bundle", "product", "package_bundle",
                "bundle_product", "product_attribute", "product_price");
        for (String table : tables) {
            Map<String, Object> sequence = jdbc.queryForMap("""
                    SELECT s.start_value, s.min_value, s.max_value, s.increment_by, s.cycle
                    FROM pg_sequences s
                    WHERE format('%I.%I', s.schemaname, s.sequencename)::regclass
                          = pg_get_serial_sequence(?, 'id')::regclass
                    """, table);
            assertThat(sequence).as(table).containsAllEntriesOf(Map.of(
                    "start_value", 1_000_000L,
                    "min_value", 1_000_000L,
                    "max_value", 99_999_999L,
                    "increment_by", 1L,
                    "cycle", false));
        }
    }

    @Test
    void refusesToGenerateAnIdBeyond99999999() {
        jdbc.queryForObject("SELECT setval(pg_get_serial_sequence('package', 'id'), 99999999)", Long.class);

        assertThatThrownBy(() -> insertPackage("PKG_ONE_TOO_MANY"))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class,
                        e -> assertThat(e.getSQLState()).isEqualTo(SEQUENCE_LIMIT_EXCEEDED));
    }

    // The identity range only limits generated ids; the CHECK also stops an explicitly supplied id
    // outside 7-8 digits, in every table.
    @Test
    void rejectsAnExplicitIdOutsideSevenOrEightDigitsInEveryTable() {
        insertPackage("PKG_RANGE");
        insertBundle("BND_RANGE", "PAYMENT");
        insertProduct("PO_RANGE", "PAYMENT");
        insertPackageBundle("PKG_RANGE", "BND_RANGE", null, 1, 1, 1);

        for (long outOfRange : new long[] { 999_999L, 100_000_000L }) {
            assertRejected(() -> jdbc.update("""
                    INSERT INTO release (id, release_id, release_number, file_name, created_by)
                    VALUES (?, '9.9', 99, 'x.xlsx', 'test')
                    """, outOfRange), CHECK_VIOLATION, "chk_release_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO package (id, package_id, version, name, in_sales, subscription_type, release_id)
                    VALUES (?, 'PKG_X', 1, 'X', true, 'DEVICE', ?)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_package_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO bundle (id, bundle_id, name, bundle_type, release_id) VALUES (?, 'BND_X', 'X', 'PAYMENT', ?)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_bundle_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO product (id, product_id, name, product_type, release_id) VALUES (?, 'PO_X', 'X', 'PAYMENT', ?)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_product_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO package_bundle
                        (id, package_id, release_id, bundle_id, parent_bundle_id, min_select, max_select, display_order)
                    VALUES (?, 'PKG_RANGE', ?, 'BND_RANGE', NULL, 1, 1, 2)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_package_bundle_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO bundle_product (id, package_id, release_id, bundle_id, product_id, display_order)
                    VALUES (?, 'PKG_RANGE', ?, 'BND_RANGE', 'PO_RANGE', 1)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_bundle_product_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO product_attribute (id, product_id, name, value, release_id)
                    VALUES (?, 'PO_RANGE', 'RAM', '8 GB', ?)
                    """, outOfRange, R1), CHECK_VIOLATION, "chk_product_attribute_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO product_price
                        (id, product_id, charge_id, price_kind, charge_type, amount, currency, valid_from, created_by)
                    VALUES (?, 'PO_RANGE', 'CHG_RANGE', 'REGULAR', 'ONE_TIME', 1.00, 'INR', now(), 'test')
                    """, outOfRange), CHECK_VIOLATION, "chk_product_price_id_range");
        }
    }

    // Both edges of the range are valid in every table, so a bound that is off by one in any
    // table's CHECK would fail here.
    @Test
    void acceptsExplicitIdsAtBothEndsOfTheRangeInEveryTable() {
        long low = 1_000_000L;
        long high = 99_999_999L;
        // The release inserted before each test already has the generated id 1000000.
        jdbc.update("""
                INSERT INTO release (id, release_id, release_number, file_name, created_by)
                VALUES (?, ?, 1, 'x.xlsx', 'test')
                """, high, R2);
        for (long id : new long[] { low, high }) {
            String suffix = id == low ? "LOW" : "HIGH";
            jdbc.update("""
                    INSERT INTO package (id, package_id, version, name, in_sales, subscription_type, release_id)
                    VALUES (?, ?, 1, 'X', true, 'DEVICE', ?)
                    """, id, "PKG_" + suffix, R1);
            jdbc.update("""
                    INSERT INTO bundle (id, bundle_id, name, bundle_type, release_id) VALUES (?, ?, 'X', 'PAYMENT', ?)
                    """, id, "BND_" + suffix, R1);
            jdbc.update("""
                    INSERT INTO product (id, product_id, name, product_type, release_id) VALUES (?, ?, 'X', 'PAYMENT', ?)
                    """, id, "PO_" + suffix, R1);
        }
        jdbc.update("""
                INSERT INTO package_bundle
                    (id, package_id, release_id, bundle_id, parent_bundle_id, min_select, max_select, display_order)
                VALUES (?, 'PKG_LOW', ?, 'BND_LOW', NULL, 1, 1, 1),
                       (?, 'PKG_LOW', ?, 'BND_HIGH', NULL, 1, 1, 2)
                """, low, R1, high, R1);
        jdbc.update("""
                INSERT INTO bundle_product (id, package_id, release_id, bundle_id, product_id, display_order)
                VALUES (?, 'PKG_LOW', ?, 'BND_LOW', 'PO_LOW', 1),
                       (?, 'PKG_LOW', ?, 'BND_LOW', 'PO_HIGH', 2)
                """, low, R1, high, R1);
        jdbc.update("""
                INSERT INTO product_attribute (id, product_id, name, value, release_id)
                VALUES (?, 'PO_LOW', 'RAM', '8 GB', ?),
                       (?, 'PO_LOW', 'Storage', '256 GB', ?)
                """, low, R1, high, R1);
        jdbc.update("""
                INSERT INTO product_price
                    (id, product_id, charge_id, price_kind, charge_type, amount, currency, valid_from, valid_to,
                     created_by)
                VALUES (?, 'PO_LOW', 'CHG_LOW', 'REGULAR', 'ONE_TIME', 1.00, 'INR', ?, ?, 'test'),
                       (?, 'PO_LOW', 'CHG_LOW', 'REGULAR', 'ONE_TIME', 1.00, 'INR', ?, NULL, 'test')
                """, low, JAN_1, JAN_20, high, JAN_20);

        for (String table : List.of("release", "package", "bundle", "product", "package_bundle", "bundle_product",
                "product_attribute", "product_price")) {
            assertThat(count(table + " WHERE id IN (1000000, 99999999)", null))
                    .as("rows with both boundary ids in %s", table).isEqualTo(2);
        }
    }

    @Test
    void aNewReleaseIsADraft() {
        assertThat(jdbc.queryForObject("SELECT status FROM release WHERE release_id = ?", String.class, R1))
                .isEqualTo("DRAFT");
    }

    @Test
    void rejectsAReleaseWithAnUnknownStatus() {
        assertRejected(() -> jdbc.update("""
                INSERT INTO release (release_id, release_number, status, file_name, created_by)
                VALUES (?, 1, 'PUBLISHED', 'x.xlsx', 'test')
                """, R2), CHECK_VIOLATION, "chk_release_status");
    }

    @Test
    void rejectsTwoReleasesWithTheSameReleaseNumber() {
        insertRelease(R2, 1);

        assertRejected(() -> insertRelease(R3, 1), UNIQUE_VIOLATION, "uq_release_release_number");
    }

    @Test
    void rejectsTwoReleasesWithTheSameReleaseId() {
        insertRelease(R2, 1);

        assertRejected(() -> insertRelease(R2, 2), UNIQUE_VIOLATION, "uq_release_release_id");
    }

    @Test
    void rejectsANegativeReleaseNumber() {
        assertRejected(() -> insertRelease(R2, -1), CHECK_VIOLATION, "chk_release_release_number");
    }

    private void assertRejected(ThrowingCallable insert, String sqlState, String constraint) {
        assertThatThrownBy(insert)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(sqlState);
                    ServerErrorMessage server = e.getServerErrorMessage();
                    assertThat(server).isNotNull();
                    assertThat(server.getConstraint()).isEqualTo(constraint);
                });
    }

    private void insertRelease(String releaseId, int releaseNumber) {
        jdbc.update("INSERT INTO release (release_id, release_number, file_name, created_by) VALUES (?, ?, ?, 'test')",
                releaseId, releaseNumber, "release-" + releaseId + ".xlsx");
    }

    /** Version 1 of the package, in release R1 and not rolled out. */
    private String insertPackage(String packageId) {
        insertPackageVersion(packageId, 1, R1, null, null);
        return packageId;
    }

    private void insertPackageVersion(String packageId, int version, String releaseId, OffsetDateTime startDate,
            OffsetDateTime endDate) {
        jdbc.update("""
                INSERT INTO package (package_id, version, name, in_sales, subscription_type, release_id, start_date,
                                     end_date)
                VALUES (?, ?, ?, true, 'DEVICE', ?, ?, ?)
                """, packageId, version, packageId + " name", releaseId, startDate, endDate);
    }

    private String insertBundle(String bundleId, String type) {
        jdbc.update("INSERT INTO bundle (bundle_id, name, bundle_type, release_id) VALUES (?, ?, ?, ?)",
                bundleId, bundleId + " name", type, R1);
        return bundleId;
    }

    private String insertProduct(String productId, String type) {
        jdbc.update("INSERT INTO product (product_id, name, product_type, release_id) VALUES (?, ?, ?, ?)",
                productId, productId + " name", type, R1);
        return productId;
    }

    private void insertPackageBundle(String pkg, String bundle, String parent, int minSelect, Integer maxSelect,
            int displayOrder) {
        insertPackageBundle(R1, pkg, bundle, parent, minSelect, maxSelect, displayOrder);
    }

    private void insertPackageBundle(String release, String pkg, String bundle, String parent, int minSelect,
            Integer maxSelect, int displayOrder) {
        jdbc.update("""
                INSERT INTO package_bundle
                    (package_id, release_id, bundle_id, parent_bundle_id, min_select, max_select, display_order)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, pkg, release, bundle, parent, minSelect, maxSelect, displayOrder);
    }

    private void insertBundleProduct(String pkg, String bundle, String product, int displayOrder) {
        insertBundleProduct(R1, pkg, bundle, product, displayOrder);
    }

    private void insertBundleProduct(String release, String pkg, String bundle, String product, int displayOrder) {
        jdbc.update("""
                INSERT INTO bundle_product (package_id, release_id, bundle_id, product_id, display_order)
                VALUES (?, ?, ?, ?, ?)
                """, pkg, release, bundle, product, displayOrder);
    }

    private void insertAttribute(String product, String name, String value) {
        jdbc.update("INSERT INTO product_attribute (product_id, name, value, release_id) VALUES (?, ?, ?, ?)",
                product, name, value, R1);
    }

    /** A price version of the product's charge CHG_MAIN: 12 monthly payments in INR. */
    private void insertMonthlyPrice(String product, String kind, String amount, OffsetDateTime validFrom,
            OffsetDateTime validTo) {
        insertPrice(product, "CHG_MAIN", kind, "RECURRING", "MONTH", 1, 12, null, amount, validFrom, validTo);
    }

    private void insertPrice(String product, String charge, String kind, String chargeType, String period,
            Integer periodLength, Integer paymentCount, String usageUnit, String amount, OffsetDateTime validFrom,
            OffsetDateTime validTo) {
        jdbc.update("""
                INSERT INTO product_price
                    (product_id, charge_id, price_kind, charge_type, period, period_length, payment_count, usage_unit,
                     amount, currency, valid_from, valid_to, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'INR', ?, ?, 'test')
                """, product, charge, kind, chargeType, period, periodLength, paymentCount, usageUnit,
                new BigDecimal(amount), validFrom, validTo);
    }

    private long count(String fromAndWhere, String param) {
        String sql = "SELECT count(*) FROM " + fromAndWhere;
        Long result = param == null
                ? jdbc.queryForObject(sql, Long.class)
                : jdbc.queryForObject(sql, Long.class, param);
        return result;
    }
}
