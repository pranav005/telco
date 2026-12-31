package com.catalog_service.demo.catalog.admin.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.catalog_service.demo.catalog.admin.AdminProductService;
import com.catalog_service.demo.catalog.admin.MutableClock;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code PUT} and {@code GET /admin/package-definitions/{packageId}} end to end against Postgres
 * 17 (docs/catalog-redesign.md, section 15, and step 4 of section 12). Expectations come from the
 * design document: its definition example, the apply and matching rules, the error kinds of step
 * 1, and the audit tables. Stored rows are read back with plain SQL.
 *
 * <p>The service's clock is {@link #CLOCK}, reset to {@link #NOW} before each test; every fixed
 * date used is after NOW, so prices start in the future unless a test moves the clock.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PackageDefinitionsIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant JAN_1 = Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant FEB_1 = Instant.parse("2027-02-01T00:00:00Z");
    private static final Instant FEB_5 = Instant.parse("2027-02-05T00:00:00Z");
    private static final Instant FEB_10 = Instant.parse("2027-02-10T00:00:00Z");
    private static final Instant FEB_12 = Instant.parse("2027-02-12T00:00:00Z");
    private static final Instant MAR_1 = Instant.parse("2027-03-01T00:00:00Z");
    private static final Instant MAR_2 = Instant.parse("2027-03-02T00:00:00Z");
    private static final Instant APR_1 = Instant.parse("2027-04-01T00:00:00Z");
    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String IPHONE = "PKG_IPHONE_17_BLUE";
    private static final List<String> TABLES = List.of("package", "bundle", "product", "package_bundle",
            "bundle_product", "product_attribute", "product_price", "import_run", "import_run_package");

    /** The definition example of section 15, verbatim. */
    private static final String SECTION_15_EXAMPLE = """
            { "schemaVersion": 1,
              "packageId": "PKG_IPHONE_17_BLUE",
              "name": "iPhone 17 Blue",
              "products": [
                { "productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                  "attributes": { "RAM": "8 GB", "Storage": "256 GB" } },
                { "productId": "PO_12_IPHONE_17", "name": "12 monthly payments", "productType": "PAYMENT",
                  "attributes": { "months": "12" },
                  "prices": [ { "chargeType": "MONTHLY", "amount": 7000.00, "currency": "INR",
                                "installments": 12 } ] } ],
              "bundles": [
                { "bundleId": "BND_IPHONE_17_BLUE_SPEC", "name": "Specification", "type": "SPECIFICATION",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "SPEC_IPHONE_17_BLUE", "selection": "MANDATORY" } ] },
                { "bundleId": "BND_PAYMENT_OPTIONS", "name": "Payment options", "type": "PAYMENT",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "PO_12_IPHONE_17", "selection": "DEFAULT" } ] } ] }
            """;

    /**
     * The iPhone example of section 4 as a definition: an undated regular price with a sale
     * (section 15's apply example), dated regular prices that auto-close each other, a one-time
     * price and the optional insurance.
     */
    private static final String FULL_IPHONE = """
            { "schemaVersion": 1, "packageId": "PKG_IPHONE_17_BLUE", "name": "iPhone 17 Blue",
              "products": [
                { "productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                  "attributes": { "RAM": "8 GB", "Storage": "256 GB",
                                  "imageUrl": "https://cdn.example/iphone17-blue.png" } },
                { "productId": "PO_OTC_IPHONE_17", "name": "One-time payment", "productType": "PAYMENT",
                  "prices": [ { "chargeType": "ONE_TIME", "amount": 79900.00, "currency": "INR" } ] },
                { "productId": "PO_12_IPHONE_17", "name": "12 monthly payments", "productType": "PAYMENT",
                  "attributes": { "months": "12" },
                  "prices": [ { "chargeType": "MONTHLY", "amount": 7000.00, "currency": "INR", "installments": 12 },
                              { "chargeType": "MONTHLY", "amount": 6300.00, "currency": "INR", "installments": 12,
                                "validFrom": "2027-02-01T00:00:00Z", "validTo": "2027-02-10T00:00:00Z" } ] },
                { "productId": "PO_24_IPHONE_17", "name": "24 monthly payments", "productType": "PAYMENT",
                  "prices": [ { "chargeType": "MONTHLY", "amount": 3500.00, "currency": "INR", "installments": 24,
                                "validFrom": "2027-03-01T00:00:00Z" },
                              { "chargeType": "MONTHLY", "amount": 3700.00, "currency": "INR", "installments": 24,
                                "validFrom": "2026-11-01T00:00:00Z" } ] },
                { "productId": "PO_INS_MONTHLY_IP17", "name": "Device insurance", "productType": "PAYMENT",
                  "prices": [ { "chargeType": "MONTHLY", "amount": 299.00, "currency": "INR" } ] } ],
              "bundles": [
                { "bundleId": "BND_IPHONE_17_BLUE_SPEC", "name": "Specification", "type": "SPECIFICATION",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "SPEC_IPHONE_17_BLUE", "selection": "MANDATORY" } ] },
                { "bundleId": "BND_PAYMENT_OPTIONS", "name": "Payment options", "type": "PAYMENT",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "PO_OTC_IPHONE_17" },
                             { "productId": "PO_12_IPHONE_17", "selection": "DEFAULT" },
                             { "productId": "PO_24_IPHONE_17" } ] },
                { "bundleId": "BND_DEVICE_INSURANCE", "name": "Device insurance", "type": "SERVICE",
                  "required": false, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "PO_INS_MONTHLY_IP17" } ] } ] }
            """;

    /** The nested example of section 4, with the specification and payment bundles S4 and S5 need. */
    private static final String NESTED_EXAMPLE = """
            { "schemaVersion": 1, "packageId": "PKG_EXAMPLE", "name": "Example",
              "products": [
                { "productId": "SPEC_EXAMPLE", "name": "Example", "productType": "SPECIFICATION" },
                { "productId": "SRV_SCREEN_REPLACEMENT", "name": "Screen replacement", "productType": "SERVICE" },
                { "productId": "PO_INS_MONTHLY", "name": "Insurance", "productType": "PAYMENT",
                  "prices": [ { "chargeType": "MONTHLY", "amount": 299.00, "currency": "INR" } ] },
                { "productId": "PO_OTC_EXAMPLE", "name": "One-time payment", "productType": "PAYMENT",
                  "prices": [ { "chargeType": "ONE_TIME", "amount": 999.00, "currency": "INR" } ] } ],
              "bundles": [
                { "bundleId": "BND_EXAMPLE_SPEC", "name": "Specification", "type": "SPECIFICATION",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "SPEC_EXAMPLE", "selection": "MANDATORY" } ] },
                { "bundleId": "BND_PROTECTION", "name": "Protection", "type": "SERVICE",
                  "required": false, "minSelect": 1,
                  "items": [ { "productId": "SRV_SCREEN_REPLACEMENT" },
                             { "bundleId": "BND_DEVICE_INSURANCE", "name": "Device insurance", "type": "SERVICE",
                               "required": false, "minSelect": 1, "maxSelect": 1,
                               "items": [ { "productId": "PO_INS_MONTHLY" } ] } ] },
                { "bundleId": "BND_PAYMENT_OPTIONS_EXAMPLE", "name": "Payment options", "type": "PAYMENT",
                  "required": true, "minSelect": 1, "maxSelect": 1,
                  "items": [ { "productId": "PO_OTC_EXAMPLE", "selection": "DEFAULT" } ] } ] }
            """;

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ProductPriceRepository prices;
    @TestBean
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @BeforeEach
    void emptyCatalogTablesAndResetTheClock() {
        CLOCK.setInstant(NOW);
        jdbc.execute("""
                TRUNCATE import_run_package, import_run, product_price, product_attribute, bundle_product,
                         package_bundle, product, bundle, package RESTART IDENTITY
                """);
    }

    // --- creating ---------------------------------------------------------------------------

    @Test
    void sectionFifteenExampleCreatesTheIphonePackageAsADraft() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.packageId").value(IPHONE))
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andExpect(jsonPath("$.dryRun").value(false))
                .andExpect(jsonPath("$.created.products").value(contains("PO_12_IPHONE_17", "SPEC_IPHONE_17_BLUE")))
                .andExpect(jsonPath("$.created.bundles").value(contains("BND_IPHONE_17_BLUE_SPEC", "BND_PAYMENT_OPTIONS")))
                .andExpect(jsonPath("$.created.prices", hasSize(1)))
                .andExpect(jsonPath("$.created.prices[0].productId").value("PO_12_IPHONE_17"))
                .andExpect(jsonPath("$.created.prices[0].kind").value("REGULAR"))
                .andExpect(jsonPath("$.created.prices[0].validFrom").value("2026-11-01T00:00:00Z"))
                .andExpect(jsonPath("$.created.prices[0].validTo").isEmpty())
                .andExpect(jsonPath("$.reused.products", hasSize(0)))
                .andExpect(jsonPath("$.reused.bundles", hasSize(0)))
                .andExpect(jsonPath("$.replaced.name").value(false))
                .andExpect(jsonPath("$.replaced.tree").value(false))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(jdbc.queryForMap("SELECT name, status, activated_at FROM package WHERE package_id = ?", IPHONE))
                .containsEntry("name", "iPhone 17 Blue").containsEntry("status", "DRAFT")
                .containsEntry("activated_at", null);
        assertThat(jdbc.queryForList("SELECT bundle_id || ':' || name || ':' || bundle_type FROM bundle ORDER BY bundle_id",
                String.class)).containsExactly("BND_IPHONE_17_BLUE_SPEC:Specification:SPECIFICATION",
                        "BND_PAYMENT_OPTIONS:Payment options:PAYMENT");
        assertThat(packageBundleRows(IPHONE)).containsExactly(
                "BND_IPHONE_17_BLUE_SPEC parent=null required=true min=1 max=1 order=1",
                "BND_PAYMENT_OPTIONS parent=null required=true min=1 max=1 order=2");
        assertThat(bundleProductRows(IPHONE)).containsExactly(
                "BND_IPHONE_17_BLUE_SPEC SPEC_IPHONE_17_BLUE order=1 MANDATORY",
                "BND_PAYMENT_OPTIONS PO_12_IPHONE_17 order=1 DEFAULT");
        assertThat(jdbc.queryForList(
                "SELECT product_id || ':' || name || ':' || product_type || ':' || is_active FROM product ORDER BY product_id",
                String.class)).containsExactly("PO_12_IPHONE_17:12 monthly payments:PAYMENT:true",
                        "SPEC_IPHONE_17_BLUE:iPhone 17 Blue:SPECIFICATION:true");
        assertThat(jdbc.queryForList(
                "SELECT product_id || ':' || name || '=' || value FROM product_attribute ORDER BY product_id, name",
                String.class)).containsExactly("PO_12_IPHONE_17:months=12", "SPEC_IPHONE_17_BLUE:RAM=8 GB",
                        "SPEC_IPHONE_17_BLUE:Storage=256 GB");
        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(regular("7000.00", NOW, null));
        assertThat(jdbc.queryForMap("""
                SELECT charge_type, currency, installments, created_by FROM product_price
                WHERE product_id = 'PO_12_IPHONE_17'
                """)).containsEntry("charge_type", "MONTHLY").containsEntry("currency", "INR")
                .containsEntry("installments", 12).containsEntry("created_by", AdminProductService.CREATED_BY);
    }

    @Test
    void fullIphoneDefinitionStoresItsPricesTheWayThePriceApiDoes() throws Exception {
        apply(IPHONE, FULL_IPHONE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andExpect(jsonPath("$.created.bundles").value(contains("BND_DEVICE_INSURANCE",
                        "BND_IPHONE_17_BLUE_SPEC", "BND_PAYMENT_OPTIONS")))
                .andExpect(jsonPath("$.created.prices", hasSize(6)))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        // Section 15's example: a regular 7000 from apply time and a sale laid over it, no third row.
        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                regular("7000.00", NOW, null),
                sale("6300.00", FEB_1, FEB_10));
        assertThat(amountInEffect("PO_12_IPHONE_17", JAN_1)).isEqualTo("7000.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", FEB_5)).isEqualTo("6300.00");
        assertThat(amountInEffect("PO_12_IPHONE_17", FEB_10)).isEqualTo("7000.00");
        // Dated regular entries in validFrom order, each closing the one before at its start.
        assertThat(priceRows("PO_24_IPHONE_17")).containsExactly(
                regular("3700.00", NOW, MAR_1),
                regular("3500.00", MAR_1, null));
        assertThat(priceRows("PO_OTC_IPHONE_17")).containsExactly(regular("79900.00", NOW, null));
        assertThat(packageBundleRows(IPHONE)).containsExactly(
                "BND_IPHONE_17_BLUE_SPEC parent=null required=true min=1 max=1 order=1",
                "BND_PAYMENT_OPTIONS parent=null required=true min=1 max=1 order=2",
                "BND_DEVICE_INSURANCE parent=null required=false min=1 max=1 order=3");
        assertThat(bundleProductRows(IPHONE)).containsExactly(
                "BND_DEVICE_INSURANCE PO_INS_MONTHLY_IP17 order=1 OPTIONAL",
                "BND_IPHONE_17_BLUE_SPEC SPEC_IPHONE_17_BLUE order=1 MANDATORY",
                "BND_PAYMENT_OPTIONS PO_OTC_IPHONE_17 order=1 OPTIONAL",
                "BND_PAYMENT_OPTIONS PO_12_IPHONE_17 order=2 DEFAULT",
                "BND_PAYMENT_OPTIONS PO_24_IPHONE_17 order=3 OPTIONAL");
    }

    @Test
    void nestedBundlesAreStoredUnderTheirParentWithItemPositionAsDisplayOrder() throws Exception {
        apply("PKG_EXAMPLE", NESTED_EXAMPLE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(packageBundleRows("PKG_EXAMPLE")).containsExactly(
                "BND_EXAMPLE_SPEC parent=null required=true min=1 max=1 order=1",
                "BND_PROTECTION parent=null required=false min=1 max=null order=2",
                "BND_DEVICE_INSURANCE parent=BND_PROTECTION required=false min=1 max=1 order=2",
                "BND_PAYMENT_OPTIONS_EXAMPLE parent=null required=true min=1 max=1 order=3");
        // The product and the nested bundle of BND_PROTECTION share one display sequence (S10).
        assertThat(bundleProductRows("PKG_EXAMPLE")).contains("BND_PROTECTION SRV_SCREEN_REPLACEMENT order=1 OPTIONAL",
                "BND_DEVICE_INSURANCE PO_INS_MONTHLY order=1 OPTIONAL");

        get("PKG_EXAMPLE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bundles[1].items[0].productId").value("SRV_SCREEN_REPLACEMENT"))
                .andExpect(jsonPath("$.bundles[1].items[1].bundleId").value("BND_DEVICE_INSURANCE"))
                .andExpect(jsonPath("$.bundles[1].items[1].items[0].productId").value("PO_INS_MONTHLY"))
                .andExpect(jsonPath("$.bundles[1].maxSelect").doesNotExist());
        apply("PKG_EXAMPLE", exported("PKG_EXAMPLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("UNCHANGED"));
    }

    @Test
    void identicalExistingProductsAndBundlesAreReusedAndAnItemMayReferToAnExistingProduct() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        String black = """
                { "schemaVersion": 1, "packageId": "PKG_IPHONE_17_BLACK", "name": "iPhone 17 Black",
                  "products": [
                    { "productId": "SPEC_IPHONE_17_BLACK", "name": "iPhone 17 Black", "productType": "SPECIFICATION",
                      "attributes": { "RAM": "8 GB" } },
                    { "productId": "PO_12_IPHONE_17", "name": "12 monthly payments", "productType": "PAYMENT",
                      "attributes": { "months": "12" },
                      "prices": [ { "chargeType": "MONTHLY", "amount": 7000, "currency": "INR",
                                    "installments": 12 } ] } ],
                  "bundles": [
                    { "bundleId": "BND_IPHONE_17_BLACK_SPEC", "name": "Specification", "type": "SPECIFICATION",
                      "required": true, "minSelect": 1, "maxSelect": 1,
                      "items": [ { "productId": "SPEC_IPHONE_17_BLACK", "selection": "MANDATORY" } ] },
                    { "bundleId": "BND_DEVICE_INSURANCE", "name": "Device insurance", "type": "SERVICE",
                      "required": true, "minSelect": 0, "maxSelect": 1,
                      "items": [ { "productId": "PO_INS_MONTHLY_IP17" } ] },
                    { "bundleId": "BND_PAYMENT_OPTIONS_BLACK", "name": "Payment options", "type": "PAYMENT",
                      "required": true, "minSelect": 1, "maxSelect": 1,
                      "items": [ { "productId": "PO_12_IPHONE_17", "selection": "DEFAULT" } ] } ] }
                """;

        apply("PKG_IPHONE_17_BLACK", black)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andExpect(jsonPath("$.created.products").value(contains("SPEC_IPHONE_17_BLACK")))
                .andExpect(jsonPath("$.created.bundles").value(contains("BND_IPHONE_17_BLACK_SPEC",
                        "BND_PAYMENT_OPTIONS_BLACK")))
                .andExpect(jsonPath("$.created.prices", hasSize(0)))
                .andExpect(jsonPath("$.reused.products").value(contains("PO_12_IPHONE_17", "PO_INS_MONTHLY_IP17")))
                .andExpect(jsonPath("$.reused.bundles").value(contains("BND_DEVICE_INSURANCE")))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(count("product WHERE product_id = 'PO_12_IPHONE_17'")).isOne();
        assertThat(count("product_price WHERE product_id = 'PO_12_IPHONE_17'")).isEqualTo(2);
        // The shared bundle has its own rules and contents in each package.
        assertThat(packageBundleRows("PKG_IPHONE_17_BLACK")).contains(
                "BND_DEVICE_INSURANCE parent=null required=true min=0 max=1 order=2");
        assertThat(packageBundleRows(IPHONE)).contains(
                "BND_DEVICE_INSURANCE parent=null required=false min=1 max=1 order=3");
    }

    // --- re-applying ------------------------------------------------------------------------

    @Test
    void reapplyingTheSameDefinitionChangesNothingAndReportsUnchanged() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        Map<String, List<Map<String, Object>>> before = modelRows();

        apply(IPHONE, FULL_IPHONE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("UNCHANGED"))
                .andExpect(jsonPath("$.created.products", hasSize(0)))
                .andExpect(jsonPath("$.created.bundles", hasSize(0)))
                .andExpect(jsonPath("$.created.prices", hasSize(0)))
                .andExpect(jsonPath("$.reused.products", hasSize(5)))
                .andExpect(jsonPath("$.reused.bundles", hasSize(3)))
                .andExpect(jsonPath("$.replaced.name").value(false))
                .andExpect(jsonPath("$.replaced.tree").value(false));

        // Only the audit tables gain rows: an applied upload is recorded even when it changes nothing.
        assertThat(modelRows()).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT outcome FROM import_run_package ORDER BY id", String.class))
                .containsExactly("CREATED", "UNCHANGED");
    }

    @Test
    void reapplyStaysUnchangedAfterTheDefinitionsOwnLaterVersionAndPostPricesClosedItsDatedRegularPrices()
            throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        addPrice("PO_24_IPHONE_17", "MONTHLY", "3400.00", 24, APR_1, null).andExpect(status().isCreated());
        assertThat(priceRows("PO_24_IPHONE_17")).containsExactly(
                regular("3700.00", NOW, MAR_1),
                regular("3500.00", MAR_1, APR_1),
                regular("3400.00", APR_1, null));

        apply(IPHONE, FULL_IPHONE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("UNCHANGED"));
    }

    @ParameterizedTest(name = "at {0}")
    @ValueSource(strings = {
            "2027-02-05T00:00:00Z",   // during the sale of PO_12_IPHONE_17
            "2027-02-12T00:00:00Z",   // after it
            "2027-03-02T00:00:00Z",   // after every dated entry has started
    })
    void reapplyStaysUnchangedDuringAndAfterOneOfItsSales(Instant at) throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        CLOCK.setInstant(at);

        apply(IPHONE, FULL_IPHONE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("UNCHANGED"));
    }

    @Test
    void undatedRegularEntryIs409PriceChangeOnExistingProductOnceADifferentRegularPriceIsInEffect()
            throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7500.00", 12, MAR_1, null).andExpect(status().isCreated());

        // Before the new price starts, 7000 is still the regular price in effect.
        CLOCK.setInstant(FEB_12);
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNCHANGED"));

        CLOCK.setInstant(MAR_2);
        Map<String, List<Map<String, Object>>> before = catalogRows();
        apply(IPHONE, FULL_IPHONE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_CHANGE_ON_EXISTING_PRODUCT"))
                .andExpect(jsonPath("$.violations[0].field").value("products[2].prices[0]"));

        assertThat(catalogRows()).isEqualTo(before);
    }

    @Test
    void exportedDefinitionReappliesAsUnchangedAlsoOnceItsDatesHavePassed() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());

        get(IPHONE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value(1))
                .andExpect(jsonPath("$.packageId").value(IPHONE))
                .andExpect(jsonPath("$.name").value("iPhone 17 Blue"))
                .andExpect(jsonPath("$.products[*].productId").value(contains("PO_12_IPHONE_17",
                        "PO_24_IPHONE_17", "PO_INS_MONTHLY_IP17", "PO_OTC_IPHONE_17", "SPEC_IPHONE_17_BLUE")))
                // The undated entry is written with the instant it was stored at.
                .andExpect(jsonPath("$.products[0].prices[0].validFrom").value("2026-11-01T00:00:00Z"))
                .andExpect(jsonPath("$.products[0].prices[0].validTo").doesNotExist())
                .andExpect(jsonPath("$.products[0].prices[1].validTo").value("2027-02-10T00:00:00Z"))
                // A closed regular version is still written without validTo.
                .andExpect(jsonPath("$.products[1].prices[0].amount").value(3700.00))
                .andExpect(jsonPath("$.products[1].prices[0].validTo").doesNotExist())
                .andExpect(jsonPath("$.products[4].attributes.imageUrl").value("https://cdn.example/iphone17-blue.png"))
                .andExpect(jsonPath("$.bundles[*].bundleId").value(contains("BND_IPHONE_17_BLUE_SPEC",
                        "BND_PAYMENT_OPTIONS", "BND_DEVICE_INSURANCE")))
                .andExpect(jsonPath("$.bundles[1].items[*].productId").value(contains("PO_OTC_IPHONE_17",
                        "PO_12_IPHONE_17", "PO_24_IPHONE_17")))
                .andExpect(jsonPath("$..id").isEmpty());
        String exported = exported(IPHONE);

        apply(IPHONE, exported).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNCHANGED"));
        CLOCK.setInstant(MAR_2);
        apply(IPHONE, exported).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNCHANGED"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "ACTIVE", "RETIRED" })
    void exportReturnsAPackageOfAnyStatus(String packageStatus) throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        jdbc.update("UPDATE package SET status = ? WHERE package_id = ?", packageStatus, IPHONE);

        get(IPHONE).andExpect(status().isOk()).andExpect(jsonPath("$.bundles", hasSize(2)));
    }

    @Test
    void exportOfAnUnknownPackageIs404() throws Exception {
        get("PKG_MISSING")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_PACKAGE"));
    }

    // --- replacing --------------------------------------------------------------------------

    @Test
    void replacingADraftReplacesOnlyItsTreeRowsAndKeepsSharedProductsBundlesAndPrices() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        String smaller = edit(FULL_IPHONE, root -> {
            root.put("name", "iPhone 17 Blue (2027)");
            ((ArrayNode) root.get("products")).remove(3);   // PO_24_IPHONE_17
            ArrayNode paymentItems = (ArrayNode) root.get("bundles").get(1).get("items");
            paymentItems.remove(2);                           // PO_24_IPHONE_17
            paymentItems.insert(0, paymentItems.remove(1));   // PO_12 before PO_OTC
            ((ArrayNode) root.get("bundles")).remove(2);      // BND_DEVICE_INSURANCE
            ((ArrayNode) root.get("products")).remove(3);     // PO_INS_MONTHLY_IP17
        });

        apply(IPHONE, smaller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("REPLACED"))
                .andExpect(jsonPath("$.replaced.name").value(true))
                .andExpect(jsonPath("$.replaced.tree").value(true))
                .andExpect(jsonPath("$.created.products", hasSize(0)))
                .andExpect(jsonPath("$.created.prices", hasSize(0)));

        assertThat(jdbc.queryForObject("SELECT name FROM package WHERE package_id = ?", String.class, IPHONE))
                .isEqualTo("iPhone 17 Blue (2027)");
        assertThat(packageBundleRows(IPHONE)).containsExactly(
                "BND_IPHONE_17_BLUE_SPEC parent=null required=true min=1 max=1 order=1",
                "BND_PAYMENT_OPTIONS parent=null required=true min=1 max=1 order=2");
        assertThat(bundleProductRows(IPHONE)).containsExactly(
                "BND_IPHONE_17_BLUE_SPEC SPEC_IPHONE_17_BLUE order=1 MANDATORY",
                "BND_PAYMENT_OPTIONS PO_12_IPHONE_17 order=1 DEFAULT",
                "BND_PAYMENT_OPTIONS PO_OTC_IPHONE_17 order=2 OPTIONAL");
        // Products, bundles, attributes and prices are shared catalog items and are never deleted.
        assertThat(count("product")).isEqualTo(5);
        assertThat(count("bundle")).isEqualTo(3);
        assertThat(count("product_attribute")).isEqualTo(4);
        assertThat(priceRows("PO_24_IPHONE_17")).hasSize(2);
        assertThat(jdbc.queryForList("SELECT outcome FROM import_run_package ORDER BY id", String.class))
                .containsExactly("CREATED", "REPLACED");
    }

    @Test
    void renamingADraftReplacesOnlyItsNameAndKeepsItsTreeRows() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        Map<String, List<Map<String, Object>>> before = catalogRows();

        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> root.put("name", "iPhone 17 Blue 256 GB")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("REPLACED"))
                .andExpect(jsonPath("$.replaced.name").value(true))
                .andExpect(jsonPath("$.replaced.tree").value(false));

        Map<String, List<Map<String, Object>>> after = catalogRows();
        assertThat(after.get("package_bundle")).isEqualTo(before.get("package_bundle"));
        assertThat(after.get("bundle_product")).isEqualTo(before.get("bundle_product"));
        assertThat(jdbc.queryForObject("SELECT name FROM package WHERE package_id = ?", String.class, IPHONE))
                .isEqualTo("iPhone 17 Blue 256 GB");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "ACTIVE", "RETIRED" })
    void activeAndRetiredPackagesAreRefusedWith409AndNothingChanges(String packageStatus) throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        jdbc.update("UPDATE package SET status = ? WHERE package_id = ?", packageStatus, IPHONE);
        Map<String, List<Map<String, Object>>> before = catalogRows();

        for (boolean dryRun : new boolean[] { false, true }) {
            apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> root.put("name", "Changed")), dryRun)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.violations", hasSize(1)))
                    .andExpect(jsonPath("$.violations[0].rule").value("PACKAGE_NOT_DRAFT"))
                    .andExpect(jsonPath("$.violations[0].field").value("packageId"));
        }

        assertThat(catalogRows()).isEqualTo(before);
    }

    // --- dry run and audit ------------------------------------------------------------------

    @Test
    void dryRunWritesNothingAndReportsTheSameAsARealApply() throws Exception {
        String dryReport = apply(IPHONE, FULL_IPHONE, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andReturn().getResponse().getContentAsString();
        for (String table : TABLES) {
            assertThat(count(table)).as(table).isZero();
        }

        String realReport = apply(IPHONE, FULL_IPHONE, false)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(withoutDryRun(dryReport)).isEqualTo(withoutDryRun(realReport));
    }

    @Test
    void dryRunOfAReplacementWritesNothingAndReportsTheSameAsARealApply() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        Map<String, List<Map<String, Object>>> before = catalogRows();

        String larger = edit(SECTION_15_EXAMPLE, root -> {
            ((ArrayNode) root.get("products")).addObject().put("productId", "PO_24_IPHONE_17")
                    .put("name", "24 monthly payments").put("productType", "PAYMENT").putArray("prices").addObject()
                    .put("chargeType", "MONTHLY").put("amount", 3700).put("currency", "INR").put("installments", 24);
            items(root, 1).addObject().put("productId", "PO_24_IPHONE_17");
        });

        String dryReport = apply(IPHONE, larger, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("REPLACED"))
                .andExpect(jsonPath("$.created.products").value(contains("PO_24_IPHONE_17")))
                .andExpect(jsonPath("$.replaced.tree").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(catalogRows()).isEqualTo(before);

        String realReport = apply(IPHONE, larger, false).andReturn().getResponse().getContentAsString();
        assertThat(withoutDryRun(dryReport)).isEqualTo(withoutDryRun(realReport));
    }

    @Test
    void anAppliedDefinitionWritesOneAuditRunAndOnePackageRowWithItsOutcomeAndHash() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());

        assertThat(jdbc.queryForMap("SELECT channel, source_name, created_by FROM import_run"))
                .containsEntry("channel", "JSON").containsEntry("source_name", null)
                .containsEntry("created_by", AdminProductService.CREATED_BY);
        Map<String, Object> runPackage = jdbc.queryForMap("""
                SELECT r.id = p.import_run_id AS same_run, p.package_id, p.outcome, p.definition_hash
                FROM import_run r JOIN import_run_package p ON p.import_run_id = r.id
                """);
        assertThat(runPackage).containsEntry("same_run", true).containsEntry("package_id", IPHONE)
                .containsEntry("outcome", "CREATED");
        assertThat((String) runPackage.get("definition_hash")).matches("[0-9a-f]{64}");
    }

    @Test
    void theDefinitionHashIgnoresLayoutAndProductOrderButNotContent() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        String reordered = edit(SECTION_15_EXAMPLE, root -> {
            ArrayNode products = (ArrayNode) root.get("products");
            products.insert(0, products.remove(1));
            ObjectNode price = (ObjectNode) products.get(0).get("prices").get(0);
            price.put("amount", new BigDecimal("7000"));
        });
        apply(IPHONE, reordered).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNCHANGED"));
        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> root.put("name", "Renamed")))
                .andExpect(status().isOk());

        List<String> hashes = jdbc.queryForList("SELECT definition_hash FROM import_run_package ORDER BY id",
                String.class);
        assertThat(hashes).hasSize(3);
        assertThat(hashes.get(1)).isEqualTo(hashes.get(0));
        assertThat(hashes.get(2)).isNotEqualTo(hashes.get(0));
    }

    // --- warnings ---------------------------------------------------------------------------

    @Test
    void warningsListThePublishRulesActivateWouldRejectAndTheDraftIsStillCreated() throws Exception {
        String incomplete = edit(SECTION_15_EXAMPLE, root -> {
            product(root, 1).remove("prices");   // an unpriced PAYMENT product: S6
            item(root, 1, 0).remove("selection");   // the required 1:1 payment options pre-select nothing: S4
        });

        apply(IPHONE, incomplete)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CREATED"))
                .andExpect(jsonPath("$.warnings[*].rule").value(contains("S4", "S6")))
                .andExpect(jsonPath("$.warnings[0].field").value("bundles[1]"))
                .andExpect(jsonPath("$.warnings[1].field").value("bundles[1].items[0]"));

        assertThat(jdbc.queryForObject("SELECT status FROM package WHERE package_id = ?", String.class, IPHONE))
                .isEqualTo("DRAFT");
    }

    @Test
    void aDefaultProductInAnOptionalBundleWarnsS5() throws Exception {
        String defaultInsurance = edit(FULL_IPHONE, root -> item(root, 2, 0).put("selection", "DEFAULT"));

        apply(IPHONE, defaultInsurance)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("S5"))
                .andExpect(jsonPath("$.warnings[0].field").value("bundles[2].items[0]"));
    }

    @Test
    void aRequiredBundleWithTooManyPreselectedProductsWarnsS4() throws Exception {
        String twoDefaults = edit(FULL_IPHONE, root -> item(root, 1, 2).put("selection", "MANDATORY"));

        apply(IPHONE, twoDefaults)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("S4"))
                .andExpect(jsonPath("$.warnings[0].field").value("bundles[1]"));
    }

    @Test
    void changingAProductsSelectionReplacesTheTreeAndExportShowsIt() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        String otcByDefault = edit(FULL_IPHONE, root -> {
            item(root, 1, 0).put("selection", "DEFAULT");
            item(root, 1, 1).remove("selection");
        });

        apply(IPHONE, otcByDefault)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("REPLACED"))
                .andExpect(jsonPath("$.replaced.name").value(false))
                .andExpect(jsonPath("$.replaced.tree").value(true))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(bundleProductRows(IPHONE)).contains("BND_PAYMENT_OPTIONS PO_OTC_IPHONE_17 order=1 DEFAULT",
                "BND_PAYMENT_OPTIONS PO_12_IPHONE_17 order=2 OPTIONAL");
        get(IPHONE)
                .andExpect(jsonPath("$.bundles[0].items[0].selection").value("MANDATORY"))
                .andExpect(jsonPath("$.bundles[1].items[*].selection").value(contains("DEFAULT", "OPTIONAL",
                        "OPTIONAL")));
        apply(IPHONE, otcByDefault).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("UNCHANGED"));
    }

    @Test
    void anOmittedSelectionIsOptionalAndHashesLikeAnExplicitOne() throws Exception {
        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> item(root, 1, 0).remove("selection")))
                .andExpect(status().isOk());

        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> item(root, 1, 0).put("selection", "OPTIONAL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("UNCHANGED"));

        List<String> hashes = jdbc.queryForList("SELECT definition_hash FROM import_run_package ORDER BY id",
                String.class);
        assertThat(hashes.get(1)).isEqualTo(hashes.get(0));
    }

    @Test
    void nestedBundleWarningsPointAtTheBundlesJsonPath() throws Exception {
        String unsatisfiable = edit(NESTED_EXAMPLE, root ->
                ((ObjectNode) root.get("bundles").get(1).get("items").get(1)).put("minSelect", 2).put("maxSelect", 2));

        apply("PKG_EXAMPLE", unsatisfiable)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("S2"))
                .andExpect(jsonPath("$.warnings[0].field").value("bundles[1].items[1]"));
    }

    @ParameterizedTest(name = "regular entry {0}")
    @ValueSource(strings = { "none", "2027-03-01T00:00:00Z" })
    void saleOfANewProductEndingWithoutARegularPriceWarnsNoRegularPriceAfterSale(String regularFrom)
            throws Exception {
        String saleOnly = edit(SECTION_15_EXAMPLE, root -> {
            ArrayNode entries = (ArrayNode) root.get("products").get(1).get("prices");
            ObjectNode sale = (ObjectNode) entries.get(0);
            sale.put("validFrom", "2027-02-01T00:00:00Z");
            sale.put("validTo", "2027-02-10T00:00:00Z");
            if (!regularFrom.equals("none")) {
                entries.addObject().put("chargeType", "MONTHLY").put("amount", 7000.00).put("currency", "INR")
                        .put("installments", 12).put("validFrom", regularFrom);
            }
        });

        apply(IPHONE, saleOnly)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0].rule").value("NO_REGULAR_PRICE_AFTER_SALE"))
                .andExpect(jsonPath("$.warnings[0].field").value("products[1].prices[0].validTo"))
                // Nothing is in effect now either, which activate would reject.
                .andExpect(jsonPath("$.warnings[*].rule").value(hasItem("S6")));
    }

    // --- errors -----------------------------------------------------------------------------

    /** Every kind of malformed definition (section 15, step 1): 400 with its JSON path, nothing written. */
    static Stream<Arguments> malformedDefinitions() {
        return Stream.of(
                malformed("unknown schemaVersion", root -> root.put("schemaVersion", 2),
                        "UNSUPPORTED_SCHEMA_VERSION", "schemaVersion"),
                malformed("missing schemaVersion", root -> root.remove("schemaVersion"),
                        "INVALID_FIELD", "schemaVersion"),
                malformed("packageId differs from the path", root -> root.put("packageId", "PKG_OTHER"),
                        "PACKAGE_ID_MISMATCH", "packageId"),
                malformed("missing name", root -> root.remove("name"), "INVALID_FIELD", "name"),
                malformed("unknown product type", root -> product(root, 0).put("productType", "DEVICE"),
                        "INVALID_FIELD", "products[0].productType"),
                malformed("blank attribute value", root -> ((ObjectNode) product(root, 0).get("attributes"))
                        .put("RAM", " "), "INVALID_FIELD", "products[0].attributes[RAM]"),
                malformed("attribute value that is not text", root -> ((ObjectNode) product(root, 0)
                        .get("attributes")).put("RAM", 8), "INVALID_FIELD", "products[0].attributes"),
                malformed("null product", root -> ((ArrayNode) root.get("products")).addNull(),
                        "INVALID_FIELD", "products[2]"),
                malformed("negative amount", root -> price(root, 1, 0).put("amount", -1),
                        "INVALID_FIELD", "products[1].prices[0].amount"),
                malformed("amount with three decimals", root -> price(root, 1, 0).put("amount", 7000.001),
                        "INVALID_FIELD", "products[1].prices[0].amount"),
                malformed("lower-case currency", root -> price(root, 1, 0).put("currency", "inr"),
                        "INVALID_FIELD", "products[1].prices[0].currency"),
                malformed("validFrom without an offset", root -> price(root, 1, 0)
                        .put("validFrom", "2027-01-01T00:00:00"), "INVALID_FIELD", "products[1].prices[0].validFrom"),
                malformed("negative minSelect", root -> bundle(root, 0).put("minSelect", -1),
                        "INVALID_FIELD", "bundles[0].minSelect"),
                malformed("missing bundle type", root -> bundle(root, 1).remove("type"),
                        "INVALID_FIELD", "bundles[1].type"),
                malformed("missing required", root -> bundle(root, 1).remove("required"),
                        "INVALID_FIELD", "bundles[1].required"),
                malformed("blank item productId", root -> item(root, 1, 0).put("productId", ""),
                        "INVALID_FIELD", "bundles[1].items[0].productId"),
                malformed("unknown selection", root -> item(root, 1, 0).put("selection", "PRESELECTED"),
                        "INVALID_FIELD", "bundles[1].items[0].selection"),
                malformed("nested bundle without a name", root -> ((ArrayNode) bundle(root, 1).get("items"))
                        .addObject().put("bundleId", "BND_NESTED").put("type", "SERVICE").put("required", false)
                        .put("minSelect", 0), "INVALID_FIELD", "bundles[1].items[1].name"),
                malformed("item that is both a product and a bundle", root -> item(root, 1, 0)
                        .put("bundleId", "BND_X"), "INVALID_FIELD", "bundles[1].items[0]"),
                malformed("item that is neither a product nor a bundle", root -> item(root, 1, 0)
                        .remove("productId"), "INVALID_FIELD", "bundles[1].items[0]"),
                malformed("nested bundle with an invalid field", root -> items(root, 1).addObject()
                        .put("bundleId", "BND_NESTED").put("name", "Nested").put("type", "BOX").put("required", false)
                        .put("minSelect", 0), "INVALID_FIELD", "bundles[1].items[1].type"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedDefinitions")
    void malformedDefinitionIs400WithItsJsonPathAndNothingIsWritten(String description, String body, String rule,
            String field) throws Exception {
        apply(IPHONE, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[*].rule").value(hasItem(rule)))
                .andExpect(jsonPath("$.violations[*].field").value(hasItem(field)));

        assertNothingWritten();
    }

    @Test
    void unreadableJsonAndAnAttributeNamedTwiceAre400() throws Exception {
        apply(IPHONE, "{\"schemaVersion\": 1, ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].rule").value("MALFORMED_JSON"));
        apply(IPHONE, SECTION_15_EXAMPLE.replace("\"Storage\": \"256 GB\"", "\"RAM\": \"16 GB\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value("products[0].attributes"))
                .andExpect(jsonPath("$.violations[0].message").value("RAM appears more than once"));
        mockMvc.perform(put("/admin/package-definitions/{packageId}", IPHONE).param("dryRun", "maybe")
                        .contentType(MediaType.APPLICATION_JSON).content(SECTION_15_EXAMPLE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("dryRun"));

        assertNothingWritten();
    }

    @Test
    void everyInvalidFieldIsListedTogether() throws Exception {
        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> {
            root.put("packageId", "PKG_OTHER");
            root.remove("name");
            price(root, 1, 0).put("currency", "rupees");
            bundle(root, 0).put("minSelect", -1);
        }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder("bundles[0].minSelect", "name",
                        "products[1].prices[0].currency", "packageId")));
    }

    /** Every reference and rule error (section 15, step 1): 422 with its JSON path, nothing written. */
    static Stream<Arguments> definitionsBreakingARule() {
        return Stream.of(
                broken("item refers to an unknown product", root -> items(root, 1).addObject()
                        .put("productId", "PO_MISSING"), "UNKNOWN_PRODUCT", "bundles[1].items[1].productId"),
                broken("product defined twice", root -> ((ArrayNode) root.get("products"))
                        .add(product(root, 1).deepCopy()), "DUPLICATE_PRODUCT", "products[2].productId"),
                // The tree is read depth first, so the copy nested in bundles[0] is the first occurrence.
                broken("product placed twice", root -> items(root, 0).addObject()
                        .put("productId", "PO_12_IPHONE_17"), "DUPLICATE_PRODUCT", "bundles[1].items[0].productId"),
                broken("bundle placed twice", root -> items(root, 0).addObject().put("bundleId", "BND_PAYMENT_OPTIONS")
                        .put("name", "Payment options").put("type", "PAYMENT").put("required", false)
                        .put("minSelect", 0), "DUPLICATE_BUNDLE", "bundles[1].bundleId"),
                broken("product that no item refers to", root -> ((ArrayNode) root.get("products")).addObject()
                        .put("productId", "SRV_UNUSED").put("name", "Unused").put("productType", "SERVICE"),
                        "UNREFERENCED_PRODUCT", "products[2].productId"),
                broken("maxSelect below minSelect", root -> bundle(root, 0).put("maxSelect", 0),
                        "S3", "bundles[0].maxSelect"),
                broken("price of a product that is not PAYMENT", root -> product(root, 0)
                        .set("prices", product(root, 1).get("prices").deepCopy()),
                        "NOT_PAYMENT_PRODUCT", "products[0].prices"),
                broken("one-time price with installments", root -> price(root, 1, 0).put("chargeType", "ONE_TIME"),
                        "ONE_TIME_WITH_INSTALLMENTS", "products[1].prices[0].installments"),
                broken("validFrom in the past", root -> price(root, 1, 0).put("validFrom", "2026-10-31T23:59:59Z"),
                        "VALID_FROM_IN_PAST", "products[1].prices[0].validFrom"),
                broken("sale ending before it starts", root -> prices(root, 1).addObject().put("chargeType", "MONTHLY")
                        .put("amount", 6300).put("currency", "INR").put("installments", 12)
                        .put("validFrom", "2027-02-10T00:00:00Z").put("validTo", "2027-02-01T00:00:00Z"),
                        "VALID_TO_NOT_AFTER_VALID_FROM", "products[1].prices[1].validTo"),
                broken("two regular entries starting together", root -> {
                    price(root, 1, 0).put("validFrom", "2027-01-01T00:00:00Z");
                    prices(root, 1).add(price(root, 1, 0).deepCopy().put("amount", 7500));
                }, "PRICE_OVERLAP", "products[1].prices[1].validFrom"),
                broken("overlapping sales", root -> {
                    prices(root, 1).addObject().put("chargeType", "MONTHLY").put("amount", 6300).put("currency", "INR")
                            .put("installments", 12).put("validFrom", "2027-02-01T00:00:00Z")
                            .put("validTo", "2027-02-20T00:00:00Z");
                    prices(root, 1).addObject().put("chargeType", "MONTHLY").put("amount", 6000).put("currency", "INR")
                            .put("installments", 12).put("validFrom", "2027-02-05T00:00:00Z")
                            .put("validTo", "2027-02-10T00:00:00Z");
                }, "SALE_OVERLAP", "products[1].prices[2].validFrom"),
                broken("undated regular entry next to a dated one", root -> prices(root, 1)
                        .add(price(root, 1, 0).deepCopy().put("validFrom", "2027-03-01T00:00:00Z")),
                        "MIXED_REGULAR_ENTRIES", "products[1].prices"),
                broken("two undated regular entries", root -> prices(root, 1).add(price(root, 1, 0).deepCopy()),
                        "MIXED_REGULAR_ENTRIES", "products[1].prices"),
                broken("sale without validFrom", root -> prices(root, 1).addObject().put("chargeType", "MONTHLY")
                        .put("amount", 6300).put("currency", "INR").put("installments", 12)
                        .put("validTo", "2027-02-10T00:00:00Z"), "SALE_NEEDS_VALID_FROM", "products[1].prices[1].validFrom"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("definitionsBreakingARule")
    void definitionBreakingARuleIs422WithItsJsonPathAndNothingIsWritten(String description, String body, String rule,
            String field) throws Exception {
        for (boolean dryRun : new boolean[] { true, false }) {
            apply(IPHONE, body, dryRun)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                    .andExpect(jsonPath("$.violations", hasSize(1)))
                    .andExpect(jsonPath("$.violations[0].rule").value(rule))
                    .andExpect(jsonPath("$.violations[0].field").value(field));
        }

        assertNothingWritten();
    }

    @Test
    void everyRuleErrorIsListedTogether() throws Exception {
        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> {
            items(root, 1).addObject().put("productId", "PO_MISSING");
            bundle(root, 0).put("maxSelect", 0);
            price(root, 1, 0).put("validFrom", "2026-01-01T00:00:00Z");
        }))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("UNKNOWN_PRODUCT", "S3",
                        "VALID_FROM_IN_PAST")));

        assertNothingWritten();
    }

    @Test
    void aMalformedDefinitionIs400EvenWhenItAlsoBreaksRules() throws Exception {
        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> {
            items(root, 1).addObject().put("productId", "PO_MISSING");
            root.remove("name");
        }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].field").value("name"));
    }

    @Test
    void ruleErrorsTakePrecedenceOverConflictsAndThe422ListsBoth() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());
        jdbc.update("UPDATE package SET status = 'ACTIVE' WHERE package_id = ?", IPHONE);
        Map<String, List<Map<String, Object>>> before = catalogRows();

        apply(IPHONE, edit(SECTION_15_EXAMPLE, root -> {
            items(root, 1).addObject().put("productId", "PO_MISSING");
            product(root, 0).put("name", "Different name");
        }))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("UNKNOWN_PRODUCT",
                        "PACKAGE_NOT_DRAFT", "PRODUCT_DIFFERS")));

        assertThat(catalogRows()).isEqualTo(before);
    }

    @Test
    void existingProductThatDiffersIs409() throws Exception {
        mockMvc.perform(post("/admin/products").contentType(MediaType.APPLICATION_JSON).content("""
                {"productId": "PO_12_IPHONE_17", "name": "Twelve payments", "productType": "PAYMENT",
                 "attributes": [{"name": "months", "value": "12"}]}
                """)).andExpect(status().isCreated());

        apply(IPHONE, SECTION_15_EXAMPLE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("PRODUCT_DIFFERS",
                        "PRICE_CHANGE_ON_EXISTING_PRODUCT")))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder("products[1]",
                        "products[1].prices[0]")));

        assertThat(count("package")).isZero();
        assertThat(count("product")).isOne();
    }

    @Test
    void existingProductWithDifferentAttributesIs409() throws Exception {
        apply(IPHONE, SECTION_15_EXAMPLE).andExpect(status().isOk());

        apply("PKG_OTHER", edit(SECTION_15_EXAMPLE, root -> {
            root.put("packageId", "PKG_OTHER");
            ((ObjectNode) product(root, 0).get("attributes")).put("Storage", "512 GB");
        }))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("PRODUCT_DIFFERS"))
                .andExpect(jsonPath("$.violations[0].field").value("products[0]"))
                .andExpect(jsonPath("$.violations[0].message").value(containsString("attributes")));
    }

    @Test
    void existingBundleThatDiffersIs409() throws Exception {
        jdbc.update("INSERT INTO bundle (bundle_id, name, bundle_type) VALUES ('BND_PAYMENT_OPTIONS', 'Payment options', 'SERVICE')");

        apply(IPHONE, SECTION_15_EXAMPLE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("BUNDLE_DIFFERS"))
                .andExpect(jsonPath("$.violations[0].field").value("bundles[1]"));

        assertThat(count("package")).isZero();
        assertThat(count("product")).isZero();
    }

    @Test
    void priceEntryOfAnExistingProductMatchingNoStoredVersionIs409() throws Exception {
        apply(IPHONE, FULL_IPHONE).andExpect(status().isOk());
        Map<String, List<Map<String, Object>>> before = catalogRows();

        apply(IPHONE, edit(FULL_IPHONE, root -> {
            price(root, 3, 0).put("amount", 3550);                         // dated regular, other amount
            price(root, 2, 1).put("validTo", "2027-02-11T00:00:00Z");      // sale, other end
            prices(root, 4).add(price(root, 4, 0).deepCopy().put("validFrom", "2027-05-01T00:00:00Z")
                    .put("validTo", "2027-05-02T00:00:00Z"));              // a sale that was never stored
        }))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder(
                        "PRICE_CHANGE_ON_EXISTING_PRODUCT", "PRICE_CHANGE_ON_EXISTING_PRODUCT",
                        "PRICE_CHANGE_ON_EXISTING_PRODUCT")))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder("products[3].prices[0]",
                        "products[2].prices[1]", "products[4].prices[1]")));

        assertThat(catalogRows()).isEqualTo(before);
    }

    // --- concurrency ------------------------------------------------------------------------

    /**
     * Section 15, step 2: a unique violation from a concurrent create is a 409, never a 500. The
     * concurrent create is held open in its own transaction until the apply waits on it.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "INSERT INTO product (product_id, name, product_type) VALUES ('PO_12_IPHONE_17', 'Other', 'PAYMENT')",
            "INSERT INTO package (package_id, name) VALUES ('PKG_IPHONE_17_BLUE', 'Other')",
    })
    void concurrentCreateOfTheSameBusinessIdIs409AndTheApplyWritesNothing(String concurrentInsert) throws Exception {
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement statement = other.prepareStatement(concurrentInsert)) {
                statement.executeUpdate();
            }
            CompletableFuture<ResultActions> applying = CompletableFuture.supplyAsync(() -> {
                try {
                    return apply(IPHONE, SECTION_15_EXAMPLE);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            awaitALockWait();
            other.commit();

            applying.get().andExpect(status().isConflict())
                    .andExpect(jsonPath("$.violations[0].rule").value("CONCURRENT_CHANGE"));
        }

        assertThat(count("import_run")).isZero();
        assertThat(count("bundle")).isZero();
        assertThat(count("product") + count("package")).isOne();
    }

    // --- unknown fields ---------------------------------------------------------------------

    @Test
    void everyUnknownFieldIsRejectedWith400WithItsJsonPathAndNothingIsWritten() throws Exception {
        apply(IPHONE, edit(FULL_IPHONE, root -> {
            root.put("comment", "draft for review");
            product(root, 0).put("colour", "Blue");
            price(root, 2, 1).put("kind", "SALE");
            bundle(root, 1).put("layout", "radio");
            item(root, 1, 1).put("note", "default choice");
            items(root, 2).addObject().put("bundleId", "BND_NESTED").put("name", "Nested").put("type", "SERVICE")
                    .put("required", false).put("minSelect", 0).put("hidden", true)
                    .putArray("items").addObject().put("productId", "SRV_X").put("label", "x");
        }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[*].rule").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("UNKNOWN_FIELD"))))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder("comment",
                        "products[0].colour", "products[2].prices[1].kind", "bundles[1].layout",
                        "bundles[1].items[1].note", "bundles[2].items[1].hidden",
                        "bundles[2].items[1].items[0].label")));

        assertNothingWritten();
    }

    // --- helpers ----------------------------------------------------------------------------

    private void awaitALockWait() throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the apply never waited on the concurrent insert");
    }

    private void assertNothingWritten() {
        for (String table : TABLES) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    private static Arguments malformed(String description, Consumer<ObjectNode> change, String rule, String field) {
        return Arguments.of(description, edit(SECTION_15_EXAMPLE, change), rule, field);
    }

    private static Arguments broken(String description, Consumer<ObjectNode> change, String rule, String field) {
        return Arguments.of(description, edit(SECTION_15_EXAMPLE, change), rule, field);
    }

    private static String edit(String json, Consumer<ObjectNode> change) {
        ObjectNode root = (ObjectNode) JSON.readTree(json);
        change.accept(root);
        return JSON.writeValueAsString(root);
    }

    private static ObjectNode product(ObjectNode root, int index) {
        return (ObjectNode) root.get("products").get(index);
    }

    private static ArrayNode prices(ObjectNode root, int product) {
        return (ArrayNode) product(root, product).get("prices");
    }

    private static ObjectNode price(ObjectNode root, int product, int index) {
        return (ObjectNode) prices(root, product).get(index);
    }

    private static ObjectNode bundle(ObjectNode root, int index) {
        return (ObjectNode) root.get("bundles").get(index);
    }

    private static ArrayNode items(ObjectNode root, int bundle) {
        return (ArrayNode) bundle(root, bundle).get("items");
    }

    private static ObjectNode item(ObjectNode root, int bundle, int index) {
        return (ObjectNode) items(root, bundle).get(index);
    }

    private static String withoutDryRun(String report) {
        ObjectNode node = (ObjectNode) JSON.readTree(report);
        node.remove("dryRun");
        return node.toString();
    }

    private String exported(String packageId) throws Exception {
        return get(packageId).andReturn().getResponse().getContentAsString();
    }

    /** Every row of every catalog and audit table, by table, ordered by id: "nothing changed" means equal. */
    private Map<String, List<Map<String, Object>>> catalogRows() {
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        for (String table : TABLES) {
            rows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }
        return rows;
    }

    /** Like {@link #catalogRows()}, without the audit tables. */
    private Map<String, List<Map<String, Object>>> modelRows() {
        Map<String, List<Map<String, Object>>> rows = catalogRows();
        rows.remove("import_run");
        rows.remove("import_run_package");
        return rows;
    }

    private List<String> packageBundleRows(String packageId) {
        return jdbc.query("""
                SELECT bundle_id, parent_bundle_id, required, min_select, max_select, display_order
                FROM package_bundle WHERE package_id = ? ORDER BY id
                """, (rs, i) -> rs.getString("bundle_id") + " parent=" + rs.getString("parent_bundle_id")
                + " required=" + rs.getBoolean("required") + " min=" + rs.getInt("min_select")
                + " max=" + rs.getObject("max_select") + " order=" + rs.getInt("display_order"), packageId);
    }

    private List<String> bundleProductRows(String packageId) {
        return jdbc.query("""
                SELECT bundle_id, product_id, display_order, selection FROM bundle_product
                WHERE package_id = ? ORDER BY bundle_id, display_order
                """, (rs, i) -> rs.getString("bundle_id") + " " + rs.getString("product_id") + " order="
                + rs.getInt("display_order") + " " + rs.getString("selection"), packageId);
    }

    private record PriceRow(String kind, BigDecimal amount, Instant validFrom, Instant validTo) {
    }

    private static PriceRow regular(String amount, Instant validFrom, Instant validTo) {
        return new PriceRow("REGULAR", new BigDecimal(amount), validFrom, validTo);
    }

    private static PriceRow sale(String amount, Instant validFrom, Instant validTo) {
        return new PriceRow("SALE", new BigDecimal(amount), validFrom, validTo);
    }

    private List<PriceRow> priceRows(String productId) {
        return jdbc.query("""
                SELECT price_kind, amount, valid_from, valid_to FROM product_price
                WHERE product_id = ? ORDER BY valid_from, price_kind
                """,
                (rs, i) -> new PriceRow(rs.getString("price_kind"), rs.getBigDecimal("amount"),
                        toInstant(rs.getTimestamp("valid_from")), toInstant(rs.getTimestamp("valid_to"))),
                productId);
    }

    private String amountInEffect(String productId, Instant at) {
        return prices.findInEffect(productId, at).map(price -> price.getAmount().toPlainString()).orElse(null);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private int count(String fromAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromAndWhere, Integer.class);
    }

    private ResultActions apply(String packageId, String body) throws Exception {
        return apply(packageId, body, false);
    }

    private ResultActions apply(String packageId, String body, boolean dryRun) throws Exception {
        return mockMvc.perform(put("/admin/package-definitions/{packageId}", packageId)
                .param("dryRun", String.valueOf(dryRun))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions get(String packageId) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.get("/admin/package-definitions/{packageId}", packageId));
    }

    private ResultActions addPrice(String productId, String chargeType, String amount, Integer installments,
            Instant validFrom, Instant validTo) throws Exception {
        String body = """
                {"chargeType": "%s", "amount": %s, "currency": "INR", "installments": %s,
                 "validFrom": "%s", "validTo": %s}
                """.formatted(chargeType, amount, installments, validFrom,
                validTo == null ? "null" : "\"" + validTo + "\"");
        return mockMvc.perform(post("/admin/products/{productId}/prices", productId)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
