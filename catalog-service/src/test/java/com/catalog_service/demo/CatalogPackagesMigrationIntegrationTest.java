package com.catalog_service.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Schema tests for V4__catalog_packages.sql (docs/catalog-redesign.md, section 5). There are no
 * entities for these tables yet, so rows are written with plain SQL and every rejection is
 * checked against the SQLState and the name of the constraint that must fire.
 */
@SpringBootTest
@Testcontainers
class CatalogPackagesMigrationIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String CHECK_VIOLATION = "23514";
    private static final String EXCLUSION_VIOLATION = "23P01";

    private static final OffsetDateTime JAN_1 = OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN_15_10H = OffsetDateTime.of(2027, 1, 15, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN_20 = OffsetDateTime.of(2027, 1, 20, 0, 0, 0, 0, ZoneOffset.UTC);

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
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, spec, null, true, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, true, 1, 1, 2);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 3);

        long specProduct = insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");
        insertBundleProduct(pkg, spec, specProduct, 1);
        insertAttribute(specProduct, "RAM", "8 GB");
        insertAttribute(specProduct, "Storage", "256 GB");
        insertAttribute(specProduct, "imageUrl", "https://cdn.example/iphone17-blue.png");

        long otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        long po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        long po36 = insertProduct("PO_36_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, otc, 1);
        insertBundleProduct(pkg, payment, po12, 2);
        insertBundleProduct(pkg, payment, po24, 3);
        insertBundleProduct(pkg, payment, po36, 4);
        insertPrice(otc, "ONE_TIME", "79900.00", null, JAN_1, null);
        insertPrice(po12, "MONTHLY", "7000.00", 12, JAN_1, null);
        insertPrice(po24, "MONTHLY", "3700.00", 24, JAN_1, null);
        insertPrice(po36, "MONTHLY", "2600.00", 36, JAN_1, null);

        long ins = insertProduct("PO_INS_MONTHLY_IP17", "PAYMENT");
        insertBundleProduct(pkg, insurance, ins, 1);
        insertPrice(ins, "MONTHLY", "299.00", null, JAN_1, null);

        assertThat(count("package_bundle WHERE package_ref = ? AND parent_bundle_ref IS NULL", pkg)).isEqualTo(3);
        assertThat(count("bundle_product WHERE package_ref = ?", pkg)).isEqualTo(6);
        assertThat(count("product_attribute WHERE product_ref = ?", specProduct)).isEqualTo(3);
        assertThat(count("product_price WHERE valid_to IS NULL", null)).isEqualTo(5);
        String status = jdbc.queryForObject("SELECT status FROM package WHERE id = ?", String.class, pkg);
        assertThat(status).isEqualTo("DRAFT");
    }

    @Test
    void acceptsANestedBundleWhoseChildrenRestartDisplayOrder() {
        long pkg = insertPackage("PKG_EXAMPLE");
        long protection = insertBundle("BND_PROTECTION", "SERVICE");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1);
        insertPackageBundle(pkg, payment, null, true, 1, 1, 2);

        long screen = insertProduct("SRV_SCREEN_REPLACEMENT", "SERVICE");
        long ins = insertProduct("PO_INS_MONTHLY", "PAYMENT");
        insertBundleProduct(pkg, protection, screen, 2);
        insertBundleProduct(pkg, insurance, ins, 1);

        Long parent = jdbc.queryForObject(
                "SELECT parent_bundle_ref FROM package_bundle WHERE package_ref = ? AND bundle_ref = ?",
                Long.class, pkg, insurance);
        assertThat(parent).isEqualTo(protection);
    }

    @Test
    void acceptsABundleSharedByTwoPackages() {
        long first = insertPackage("PKG_FIRST");
        long second = insertPackage("PKG_SECOND");
        long shared = insertBundle("BND_SHARED", "SERVICE");
        insertPackageBundle(first, shared, null, false, 0, null, 1);
        insertPackageBundle(second, shared, null, true, 1, 1, 1);

        assertThat(count("package_bundle WHERE bundle_ref = ?", shared)).isEqualTo(2);
    }

    @Test
    void acceptsBackToBackPriceVersionsWhereOneEndsWhenTheNextStarts() {
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "MONTHLY", "7000.00", 12, JAN_1, JAN_15_10H);
        insertPrice(po12, "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20);
        insertPrice(po12, "MONTHLY", "7000.00", 12, JAN_20, null);

        assertThat(count("product_price WHERE product_ref = ?", po12)).isEqualTo(3);
    }

    @Test
    void rejectsOverlappingPricesForOneProduct() {
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertPrice(po12, "MONTHLY", "7000.00", 12, JAN_1, null);

        assertRejected(() -> insertPrice(po12, "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20),
                EXCLUSION_VIOLATION, "excl_product_price_overlap");
    }

    @Test
    void rejectsS3ProductInTwoBundlesOfOnePackage() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 2);
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);

        assertRejected(() -> insertBundleProduct(pkg, insurance, po12, 1),
                UNIQUE_VIOLATION, "uq_bundle_product_package_product");
    }

    @Test
    void rejectsS3ParentBundleThatBelongsToAnotherPackage() {
        long first = insertPackage("PKG_FIRST");
        long second = insertPackage("PKG_SECOND");
        long protection = insertBundle("BND_PROTECTION", "SERVICE");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(first, protection, null, false, 1, null, 1);

        assertRejected(() -> insertPackageBundle(second, insurance, protection, false, 1, 1, 1),
                FOREIGN_KEY_VIOLATION, "fk_package_bundle_parent");
    }

    @Test
    void rejectsS3MaxSelectBelowMinSelect() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, 2, 1, 1),
                CHECK_VIOLATION, "chk_package_bundle_max_select");
    }

    @Test
    void rejectsS3NegativeMinSelect() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");

        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, -1, null, 1),
                CHECK_VIOLATION, "chk_package_bundle_min_select");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongTopLevelBundles() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long spec = insertBundle("BND_IPHONE_17_BLUE_SPEC", "SPECIFICATION");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, spec, null, true, 1, 1, 1);

        // Both parents are null, so only NULLS NOT DISTINCT makes these two rows collide.
        assertRejected(() -> insertPackageBundle(pkg, payment, null, true, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3DuplicateDisplayOrderAmongNestedSiblings() {
        long pkg = insertPackage("PKG_EXAMPLE");
        long protection = insertBundle("BND_PROTECTION", "SERVICE");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        long repair = insertBundle("BND_REPAIR", "SERVICE");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1);

        assertRejected(() -> insertPackageBundle(pkg, repair, protection, false, 1, 1, 1),
                UNIQUE_VIOLATION, "uq_package_bundle_display_order");
    }

    @Test
    void rejectsS3BundleThatAppearsTwiceInOnePackage() {
        long pkg = insertPackage("PKG_EXAMPLE");
        long protection = insertBundle("BND_PROTECTION", "SERVICE");
        long insurance = insertBundle("BND_DEVICE_INSURANCE", "SERVICE");
        insertPackageBundle(pkg, protection, null, false, 1, null, 1);
        insertPackageBundle(pkg, insurance, null, false, 1, 1, 2);

        assertRejected(() -> insertPackageBundle(pkg, insurance, protection, false, 1, 1, 1),
                UNIQUE_VIOLATION, "pk_package_bundle");
    }

    @Test
    void rejectsABundleThatIsItsOwnParent() {
        long pkg = insertPackage("PKG_EXAMPLE");
        long protection = insertBundle("BND_PROTECTION", "SERVICE");

        assertRejected(() -> insertPackageBundle(pkg, protection, protection, false, 1, null, 1),
                CHECK_VIOLATION, "chk_package_bundle_not_own_parent");
    }

    @Test
    void rejectsS3ProductInABundleThePackageDoesNotHave() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertBundleProduct(pkg, payment, po12, 1),
                FOREIGN_KEY_VIOLATION, "fk_bundle_product_package_bundle");
    }

    @Test
    void rejectsDuplicateProductDisplayOrderWithinOneBundle() {
        long pkg = insertPackage("PKG_IPHONE_17_BLUE");
        long payment = insertBundle("BND_PAYMENT_OPTIONS", "PAYMENT");
        insertPackageBundle(pkg, payment, null, true, 1, 1, 1);
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");
        long po24 = insertProduct("PO_24_IPHONE_17", "PAYMENT");
        insertBundleProduct(pkg, payment, po12, 1);

        assertRejected(() -> insertBundleProduct(pkg, payment, po24, 1),
                UNIQUE_VIOLATION, "uq_bundle_product_display_order");
    }

    @Test
    void rejectsInstallmentsOnAOneTimePrice() {
        long otc = insertProduct("PO_OTC_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(otc, "ONE_TIME", "79900.00", 12, JAN_1, null),
                CHECK_VIOLATION, "chk_product_price_one_time_installments");
    }

    @Test
    void rejectsZeroInstallments() {
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "MONTHLY", "7000.00", 0, JAN_1, null),
                CHECK_VIOLATION, "chk_product_price_installments");
    }

    @Test
    void rejectsAPriceThatEndsBeforeItStarts() {
        long po12 = insertProduct("PO_12_IPHONE_17", "PAYMENT");

        assertRejected(() -> insertPrice(po12, "MONTHLY", "7000.00", 12, JAN_20, JAN_1),
                CHECK_VIOLATION, "chk_product_price_validity");
    }

    @Test
    void rejectsDuplicateAttributeNameOnOneProduct() {
        long spec = insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");
        insertAttribute(spec, "RAM", "8 GB");

        assertRejected(() -> insertAttribute(spec, "RAM", "16 GB"),
                UNIQUE_VIOLATION, "pk_product_attribute");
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

    private long insertPackage(String packageId) {
        return jdbc.queryForObject("INSERT INTO package (package_id, name) VALUES (?, ?) RETURNING id",
                Long.class, packageId, packageId + " name");
    }

    private long insertBundle(String bundleId, String type) {
        return jdbc.queryForObject(
                "INSERT INTO bundle (bundle_id, name, bundle_type) VALUES (?, ?, ?) RETURNING id",
                Long.class, bundleId, bundleId + " name", type);
    }

    private long insertProduct(String productId, String type) {
        return jdbc.queryForObject(
                "INSERT INTO product (product_id, name, product_type) VALUES (?, ?, ?) RETURNING id",
                Long.class, productId, productId + " name", type);
    }

    private void insertPackageBundle(long pkg, long bundle, Long parent, boolean required,
            int minSelect, Integer maxSelect, int displayOrder) {
        jdbc.update("""
                INSERT INTO package_bundle
                    (package_ref, bundle_ref, parent_bundle_ref, required, min_select, max_select, display_order)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, pkg, bundle, parent, required, minSelect, maxSelect, displayOrder);
    }

    private void insertBundleProduct(long pkg, long bundle, long product, int displayOrder) {
        jdbc.update("""
                INSERT INTO bundle_product (package_ref, bundle_ref, product_ref, display_order)
                VALUES (?, ?, ?, ?)
                """, pkg, bundle, product, displayOrder);
    }

    private void insertAttribute(long product, String name, String value) {
        jdbc.update("INSERT INTO product_attribute (product_ref, name, value) VALUES (?, ?, ?)",
                product, name, value);
    }

    private void insertPrice(long product, String chargeType, String amount, Integer installments,
            OffsetDateTime validFrom, OffsetDateTime validTo) {
        jdbc.update("""
                INSERT INTO product_price
                    (product_ref, charge_type, amount, currency, installments, valid_from, valid_to, created_by)
                VALUES (?, ?, ?, 'INR', ?, ?, ?, 'test')
                """, product, chargeType, new BigDecimal(amount), installments, validFrom, validTo);
    }

    private long count(String fromAndWhere, Long param) {
        String sql = "SELECT count(*) FROM " + fromAndWhere;
        Long result = param == null
                ? jdbc.queryForObject(sql, Long.class)
                : jdbc.queryForObject(sql, Long.class, param);
        return result;
    }
}
