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

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyCatalogTables() {
        jdbc.execute("""
                TRUNCATE product_price, product_attribute, bundle_product, package_bundle,
                         product, bundle, package RESTART IDENTITY
                """);
    }

    @Test
    void flywayCreatesTheSevenCatalogTablesAndKeepsTheOldProductsTable() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '4' AND success", Integer.class);
        assertThat(applied).isEqualTo(1);

        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'
                """, String.class);
        assertThat(tables).contains("package", "bundle", "product", "package_bundle",
                "bundle_product", "product_attribute", "product_price", "products");
    }

    @Test
    void acceptsTheIphoneExampleFlatTree() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, spec, null, true, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, true, 1, 1, 2);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 3);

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
        insertPrice(otc, "REGULAR", "ONE_TIME", "79900.00", null, JAN_1, null);
        insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 12, JAN_1, null);
        insertPrice(po24, "REGULAR", "MONTHLY", "3700.00", 24, JAN_1, null);
        insertPrice(po36, "REGULAR", "MONTHLY", "2600.00", 36, JAN_1, null);

        String ins = insertProduct("PO_INS_MONTHLY_IP17", "PAYMENT");
        insertBundleProduct(pkg, insurance, ins, 1);
        insertPrice(ins, "REGULAR", "MONTHLY", "299.00", null, JAN_1, null);

        assertThat(count("package_bundle WHERE package_id = ? AND parent_bundle_id IS NULL", pkg)).isEqualTo(3);
        assertThat(count("bundle_product WHERE package_id = ?", pkg)).isEqualTo(6);
        assertThat(count("product_attribute WHERE product_id = ?", specProduct)).isEqualTo(3);
        assertThat(count("product_price WHERE valid_to IS NULL", null)).isEqualTo(5);
        String status = jdbc.queryForObject("SELECT status FROM package WHERE package_id = ?", String.class, pkg);
        assertThat(status).isEqualTo("DRAFT");
    }

    @Test
    void acceptsANestedBundleWhoseChildrenRestartDisplayOrder() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, true, 1, 1, 2);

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
        insertPackageBundle(first, shared, null, false, 0, null, 1);
        insertPackageBundle(second, shared, null, true, 1, 1, 1);

        assertThat(count("package_bundle WHERE bundle_id = ?", shared)).isEqualTo(2);
    }

    @Test
    void acceptsBackToBackPriceVersionsOfEachKindWhereOneEndsWhenTheNextStarts() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 12, JAN_1, JAN_15_10H);
        insertPrice(po12, "REGULAR", "MONTHLY", "7500.00", 12, JAN_15_10H, null);
        insertPrice(po12, "SALE", "MONTHLY", "6300.00", 12, JAN_1, JAN_15_10H);
        insertPrice(po12, "SALE", "MONTHLY", "6000.00", 12, JAN_15_10H, JAN_20);

        assertThat(count("product_price WHERE product_id = ?", po12)).isEqualTo(4);
    }

    @Test
    void rejectsTwoOverlappingRegularPricesForOneProduct() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 12, JAN_1, null);

        assertRejected(() -> insertPrice(po12, "REGULAR", "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    @Test
    void rejectsTwoOverlappingSalesForOneProduct() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "SALE", "MONTHLY", "6300.00", 12, JAN_1, JAN_20);

        assertRejected(() -> insertPrice(po12, "SALE", "MONTHLY", "6000.00", 12, JAN_15_10H, FEB_1),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    @Test
    void acceptsASaleOverlappingARegularPriceOfTheSameProduct() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 12, JAN_1, null);
        insertPrice(po12, "SALE", "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20);

        assertThat(jdbc.queryForList(
                "SELECT price_kind FROM product_price WHERE product_id = ? ORDER BY valid_from", String.class, po12))
                .containsExactly("REGULAR", "SALE");
        // The regular price is still open-ended: the sale did not touch it.
        assertThat(count("product_price WHERE price_kind = 'REGULAR' AND valid_to IS NULL", null)).isOne();
    }

    @Test
    void rejectsASaleWithoutAnEnd() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "SALE", "MONTHLY", "6300.00", 12, JAN_15_10H, null),
                CHECK_VIOLATION, "chk_product_price_sale_has_end");
    }

    @Test
    void rejectsAnUnknownPriceKind() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "PROMO", "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20),
                CHECK_VIOLATION, "chk_product_price_kind");
    }

    @Test
    void rejectsAPriceWithoutAKind() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO product_price (product_id, charge_type, amount, currency, valid_from, created_by)
                VALUES (?, 'MONTHLY', 7000.00, 'INR', ?, 'test')
                """, po12, JAN_1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo("price_kind");
                });
    }

    @Test
    void rejectsS3ProductInTwoBundlesOfOnePackage() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 2);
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
        insertPackageBundle(first, protection, null, false, 1, null, 1);

        assertRejected(() -> insertPackageBundle(second, insurance, protection, false, 1, 1, 1),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_parent");
    }

    @Test
    void rejectsS3MaxSelectBelowMinSelect() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, 2, 1, 1),
                CHECK_VIOLATION, "chk_package_bundle_max_select");
    }

    @Test
    void rejectsS3NegativeMinSelect() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, false, -1, null, 1),
                CHECK_VIOLATION, "chk_package_bundle_min_select");
    }

    @Test
    void rejectsS3RequiredBundleWithMinSelectZero() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, 0, 1, 1),
                CHECK_VIOLATION, "chk_package_bundle_required_min_select");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongTopLevelBundles() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, spec, null, true, 1, 1, 1);

        // Both parents are null, so only NULLS NOT DISTINCT makes these two rows collide.
        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongNestedSiblings() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        String repair = insertBundle("BND_REPAIR", "SERVICE");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1);

        assertRejected(() -> insertPackageBundle(pkg, repair, protection, false, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3BundleThatAppearsTwiceInOnePackage() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");
        String insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 2);

        assertRejected(() -> insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle");
    }

    @Test
    void rejectsABundleThatIsItsOwnParent() {
        String pkg = insertPackage("PKG_EXAMPLE");
        String protection = insertBundle("BND_PROTECTION", "SERVICE");

        assertRejected(() -> insertPackageBundle(pkg, protection, protection, false, 1, null, 1),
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
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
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
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        String po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        String po36 = insertProduct("PO_36_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);
        jdbc.update("""
                INSERT INTO bundle_product (package_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, 2, 'DEFAULT'), (?, ?, ?, 3, 'MANDATORY')
                """, pkg, payment, po24, pkg, payment, po36);

        assertThat(jdbc.queryForList(
                "SELECT selection FROM bundle_product WHERE package_id = ? ORDER BY display_order", String.class, pkg))
                .containsExactly("OPTIONAL", "DEFAULT", "MANDATORY");
    }

    @Test
    void rejectsAnUnknownProductSelection() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> jdbc.update("""
                INSERT INTO bundle_product (package_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, 1, 'PRESELECTED')
                """, pkg, payment, po12), CHECK_VIOLATION, "chk_bundle_product_selection");
    }

    @Test
    void rejectsAProductPlacementWithoutASelection() {
        String pkg = insertPackage("PKG_IPHONE_17_BLUE");
        String payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO bundle_product (package_id, bundle_id, product_id, display_order, selection)
                VALUES (?, ?, ?, 1, NULL)
                """, pkg, payment, po12))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo("selection");
                });
    }

    @Test
    void rejectsInstallmentsOnAOneTimePrice() {
        String otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(otc, "REGULAR", "ONE_TIME", "79900.00", 12, JAN_1, null),
                CHECK_VIOLATION, "chk_product_price_one_time_installments");
    }

    @Test
    void rejectsZeroInstallments() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 0, JAN_1, null),
                CHECK_VIOLATION, "chk_product_price_installments");
    }

    @Test
    void rejectsAPriceThatEndsBeforeItStarts() {
        String po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "REGULAR", "MONTHLY", "7000.00", 12, JAN_20, JAN_1),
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
    void rejectsADuplicatePackageId() {
        insertPackage("PKG_IPHONE_17_BLUE");

        assertRejected(() -> insertPackage("PKG_IPHONE_17_BLUE"), UNIQUE_VIOLATION, "uq_package_package_id");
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
        long pkg = jdbc.queryForObject(
                "INSERT INTO package (package_id, name) VALUES ('PKG_A', 'A') RETURNING id", Long.class);
        long secondPkg = jdbc.queryForObject(
                "INSERT INTO package (package_id, name) VALUES ('PKG_B', 'B') RETURNING id", Long.class);
        long bundle = jdbc.queryForObject("""
                INSERT INTO bundle (bundle_id, name, bundle_type) VALUES ('BND_A', 'A', 'PAYMENT') RETURNING id
                """, Long.class);
        long product = jdbc.queryForObject("""
                INSERT INTO product (product_id, name, product_type) VALUES ('PO_A', 'A', 'PAYMENT') RETURNING id
                """, Long.class);
        long packageBundle = jdbc.queryForObject("""
                INSERT INTO package_bundle
                    (package_id, bundle_id, parent_bundle_id, required, min_select, max_select, display_order)
                VALUES ('PKG_A', 'BND_A', NULL, true, 1, 1, 1) RETURNING id
                """, Long.class);
        long bundleProduct = jdbc.queryForObject("""
                INSERT INTO bundle_product (package_id, bundle_id, product_id, display_order)
                VALUES ('PKG_A', 'BND_A', 'PO_A', 1) RETURNING id
                """, Long.class);
        long attribute = jdbc.queryForObject("""
                INSERT INTO product_attribute (product_id, name, value) VALUES ('PO_A', 'RAM', '8 GB') RETURNING id
                """, Long.class);
        long price = jdbc.queryForObject("""
                INSERT INTO product_price (product_id, price_kind, charge_type, amount, currency, valid_from, created_by)
                VALUES ('PO_A', 'REGULAR', 'ONE_TIME', 100.00, 'INR', now(), 'test') RETURNING id
                """, Long.class);

        assertThat(List.of(pkg, bundle, product, packageBundle, bundleProduct, attribute, price))
                .containsOnly(1_000_000L);
        assertThat(String.valueOf(pkg)).hasSize(7);
        assertThat(secondPkg).isEqualTo(1_000_001L);
    }

    @Test
    void everyIdSequenceIsLimitedTo1000000Through99999999() {
        List<String> tables = List.of("package", "bundle", "product", "package_bundle", "bundle_product",
                "product_attribute", "product_price");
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
        insertPackageBundle("PKG_RANGE", "BND_RANGE", null, true, 1, 1, 1);

        for (long outOfRange : new long[] { 999_999L, 100_000_000L }) {
            assertRejected(() -> jdbc.update(
                    "INSERT INTO package (id, package_id, name) VALUES (?, 'PKG_X', 'X')", outOfRange),
                    CHECK_VIOLATION, "chk_package_id_range");
            assertRejected(() -> jdbc.update(
                    "INSERT INTO bundle (id, bundle_id, name, bundle_type) VALUES (?, 'BND_X', 'X', 'PAYMENT')",
                    outOfRange), CHECK_VIOLATION, "chk_bundle_id_range");
            assertRejected(() -> jdbc.update(
                    "INSERT INTO product (id, product_id, name, product_type) VALUES (?, 'PO_X', 'X', 'PAYMENT')",
                    outOfRange), CHECK_VIOLATION, "chk_product_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO package_bundle
                        (id, package_id, bundle_id, parent_bundle_id, required, min_select, max_select, display_order)
                    VALUES (?, 'PKG_RANGE', 'BND_RANGE', NULL, true, 1, 1, 2)
                    """, outOfRange), CHECK_VIOLATION, "chk_package_bundle_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO bundle_product (id, package_id, bundle_id, product_id, display_order)
                    VALUES (?, 'PKG_RANGE', 'BND_RANGE', 'PO_RANGE', 1)
                    """, outOfRange), CHECK_VIOLATION, "chk_bundle_product_id_range");
            assertRejected(() -> jdbc.update(
                    "INSERT INTO product_attribute (id, product_id, name, value) VALUES (?, 'PO_RANGE', 'RAM', '8 GB')",
                    outOfRange), CHECK_VIOLATION, "chk_product_attribute_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO product_price
                        (id, product_id, price_kind, charge_type, amount, currency, valid_from, created_by)
                    VALUES (?, 'PO_RANGE', 'REGULAR', 'ONE_TIME', 1.00, 'INR', now(), 'test')
                    """, outOfRange), CHECK_VIOLATION, "chk_product_price_id_range");
        }
    }

    // Both edges of the range are valid in every table, so a bound that is off by one in any
    // table's CHECK would fail here.
    @Test
    void acceptsExplicitIdsAtBothEndsOfTheRangeInEveryTable() {
        long low = 1_000_000L;
        long high = 99_999_999L;
        for (long id : new long[] { low, high }) {
            String suffix = id == low ? "LOW" : "HIGH";
            jdbc.update("INSERT INTO package (id, package_id, name) VALUES (?, ?, 'X')", id, "PKG_" + suffix);
            jdbc.update("INSERT INTO bundle (id, bundle_id, name, bundle_type) VALUES (?, ?, 'X', 'PAYMENT')",
                    id, "BND_" + suffix);
            jdbc.update("INSERT INTO product (id, product_id, name, product_type) VALUES (?, ?, 'X', 'PAYMENT')",
                    id, "PO_" + suffix);
        }
        jdbc.update("""
                INSERT INTO package_bundle
                    (id, package_id, bundle_id, parent_bundle_id, required, min_select, max_select, display_order)
                VALUES (?, 'PKG_LOW', 'BND_LOW', NULL, true, 1, 1, 1),
                       (?, 'PKG_LOW', 'BND_HIGH', NULL, true, 1, 1, 2)
                """, low, high);
        jdbc.update("""
                INSERT INTO bundle_product (id, package_id, bundle_id, product_id, display_order)
                VALUES (?, 'PKG_LOW', 'BND_LOW', 'PO_LOW', 1),
                       (?, 'PKG_LOW', 'BND_LOW', 'PO_HIGH', 2)
                """, low, high);
        jdbc.update("""
                INSERT INTO product_attribute (id, product_id, name, value)
                VALUES (?, 'PO_LOW', 'RAM', '8 GB'),
                       (?, 'PO_LOW', 'Storage', '256 GB')
                """, low, high);
        jdbc.update("""
                INSERT INTO product_price
                    (id, product_id, price_kind, charge_type, amount, currency, valid_from, valid_to, created_by)
                VALUES (?, 'PO_LOW', 'REGULAR', 'ONE_TIME', 1.00, 'INR', ?, ?, 'test'),
                       (?, 'PO_LOW', 'REGULAR', 'ONE_TIME', 1.00, 'INR', ?, NULL, 'test')
                """, low, JAN_1, JAN_20, high, JAN_20);

        for (String table : List.of("package", "bundle", "product", "package_bundle", "bundle_product",
                "product_attribute", "product_price")) {
            assertThat(count(table + " WHERE id IN (1000000, 99999999)", null))
                    .as("rows with both boundary ids in %s", table).isEqualTo(2);
        }
    }

    @Test
    void rejectsUnknownPackageStatus() {
        assertRejected(() -> jdbc.update(
                        "INSERT INTO package (package_id, name, status) VALUES ('PKG_X', 'X', 'PUBLISHED')"),
                CHECK_VIOLATION, "chk_package_status");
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

    private String insertPackage(String packageId) {
        jdbc.update("INSERT INTO package (package_id, name) VALUES (?, ?)", packageId, packageId + " name");
        return packageId;
    }

    private String insertBundle(String bundleId, String type) {
        jdbc.update("INSERT INTO bundle (bundle_id, name, bundle_type) VALUES (?, ?, ?)",
                bundleId, bundleId + " name", type);
        return bundleId;
    }

    private String insertProduct(String productId, String type) {
        jdbc.update("INSERT INTO product (product_id, name, product_type) VALUES (?, ?, ?)",
                productId, productId + " name", type);
        return productId;
    }

    private void insertPackageBundle(String pkg, String bundle, String parent, boolean required,
            int minSelect, Integer maxSelect, int displayOrder) {
        jdbc.update("""
                INSERT INTO package_bundle
                    (package_id, bundle_id, parent_bundle_id, required, min_select, max_select, display_order)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, pkg, bundle, parent, required, minSelect, maxSelect, displayOrder);
    }

    private void insertBundleProduct(String pkg, String bundle, String product, int displayOrder) {
        jdbc.update("""
                INSERT INTO bundle_product (package_id, bundle_id, product_id, display_order)
                VALUES (?, ?, ?, ?)
                """, pkg, bundle, product, displayOrder);
    }

    private void insertAttribute(String product, String name, String value) {
        jdbc.update("INSERT INTO product_attribute (product_id, name, value) VALUES (?, ?, ?)",
                product, name, value);
    }

    private void insertPrice(String product, String kind, String chargeType, String amount, Integer installments,
            OffsetDateTime validFrom, OffsetDateTime validTo) {
        jdbc.update("""
                INSERT INTO product_price
                    (product_id, price_kind, charge_type, amount, currency, installments, valid_from, valid_to,
                     created_by)
                VALUES (?, ?, ?, ?, 'INR', ?, ?, ?, 'test')
                """, product, kind, chargeType, new BigDecimal(amount), installments, validFrom, validTo);
    }

    private long count(String fromAndWhere, String param) {
        String sql = "SELECT count(*) FROM " + fromAndWhere;
        Long result = param == null
                ? jdbc.queryForObject(sql, Long.class)
                : jdbc.queryForObject(sql, Long.class, param);
        return result;
    }
}
