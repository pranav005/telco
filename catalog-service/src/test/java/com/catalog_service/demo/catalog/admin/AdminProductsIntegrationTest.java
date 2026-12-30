package com.catalog_service.demo.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The products admin API end to end against Postgres 17 (docs/catalog-redesign.md, sections 8
 * and 9). Expectations come from the design document's worked example and from the product_price
 * constraints; stored rows are read back with plain SQL.
 *
 * <p>The service's clock is replaced by {@link #CLOCK}, set to {@link #NOW} before each test. NOW
 * is before every fixed date used here, so those dates stay in the future (a price version may
 * not start in the past) whatever the real date is.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AdminProductsIntegrationTest {

    private static final Instant JAN_1 = Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant JAN_15_10H = Instant.parse("2027-01-15T10:00:00Z");
    private static final Instant JAN_20 = Instant.parse("2027-01-20T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final MutableClock CLOCK = new MutableClock(NOW);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @TestBean
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @BeforeEach
    void emptyCatalogTablesAndResetTheClock() {
        CLOCK.setInstant(NOW);
        jdbc.execute("""
                TRUNCATE product_price, product_attribute, bundle_product, package_bundle,
                         product, bundle, package RESTART IDENTITY
                """);
    }

    @Test
    void createsAProductWithItsAttributesAndAnswersWithBusinessIdsOnly() throws Exception {
        String body = createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                 "attributes": [{"name": "RAM", "value": "8 GB"}, {"name": "Storage", "value": "256 GB"},
                                {"name": "imageUrl", "value": "https://cdn.example/iphone17-blue.png"}]}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("SPEC_IPHONE_17_BLUE"))
                .andExpect(jsonPath("$.name").value("iPhone 17 Blue"))
                .andExpect(jsonPath("$.productType").value("SPECIFICATION"))
                .andExpect(jsonPath("$.attributes[*].name").value(containsInAnyOrder("RAM", "Storage", "imageUrl")))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> product = jdbc.queryForMap(
                "SELECT id, name, product_type, is_active FROM product WHERE product_id = 'SPEC_IPHONE_17_BLUE'");
        assertThat(product).containsEntry("name", "iPhone 17 Blue")
                .containsEntry("product_type", "SPECIFICATION")
                .containsEntry("is_active", true);
        assertThat(body).doesNotContain(product.get("id").toString());

        List<Map<String, Object>> attributes = jdbc.queryForList(
                "SELECT id, name, value FROM product_attribute WHERE product_id = 'SPEC_IPHONE_17_BLUE'");
        assertThat(attributes).extracting(row -> row.get("name") + "=" + row.get("value"))
                .containsExactlyInAnyOrder("RAM=8 GB", "Storage=256 GB", "imageUrl=https://cdn.example/iphone17-blue.png");
        assertThat(attributes).allSatisfy(row -> assertThat(body).doesNotContain(row.get("id").toString()));
    }

    @Test
    void createsAProductWithoutAttributes() throws Exception {
        createProduct("""
                {"productId": "PO_12_IPHONE_17", "name": "12 monthly payments", "productType": "PAYMENT"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attributes", hasSize(0)));

        assertThat(count("product")).isOne();
        assertThat(count("product_attribute")).isZero();
    }

    @Test
    void duplicateProductIdIsRejectedWith409AndTheOriginalIsKept() throws Exception {
        createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                 "attributes": [{"name": "RAM", "value": "8 GB"}]}
                """).andExpect(status().isCreated());

        createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "Mistyped duplicate", "productType": "SERVICE",
                 "attributes": [{"name": "RAM", "value": "16 GB"}, {"name": "Colour", "value": "Red"}]}
                """)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("DUPLICATE_PRODUCT_ID"))
                .andExpect(jsonPath("$.violations[0].field").value("productId"));

        assertThat(jdbc.queryForMap("SELECT name, product_type FROM product WHERE product_id = 'SPEC_IPHONE_17_BLUE'"))
                .containsEntry("name", "iPhone 17 Blue").containsEntry("product_type", "SPECIFICATION");
        assertThat(jdbc.queryForList("SELECT name || '=' || value FROM product_attribute", String.class))
                .containsExactly("RAM=8 GB");
    }

    @Test
    void unknownProductTypeIsRejectedWith400AndNothingIsStored() throws Exception {
        createProduct("""
                {"productId": "DEV_IPHONE_17", "name": "iPhone 17", "productType": "DEVICE",
                 "attributes": [{"name": "RAM", "value": "8 GB"}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("productType"));

        assertThat(count("product")).isZero();
        assertThat(count("product_attribute")).isZero();
    }

    @Test
    void repeatedAttributeNamesAreRejectedWith422ListingEveryRepeatAndNothingIsStored() throws Exception {
        createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                 "attributes": [{"name": "RAM", "value": "8 GB"}, {"name": "RAM", "value": "16 GB"},
                                {"name": "Storage", "value": "256 GB"}, {"name": "Storage", "value": "512 GB"}]}
                """)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                .andExpect(jsonPath("$.violations[*].rule").value(
                        containsInAnyOrder("DUPLICATE_ATTRIBUTE", "DUPLICATE_ATTRIBUTE")))
                .andExpect(jsonPath("$.violations[*].field").value(
                        containsInAnyOrder("attributes[1].name", "attributes[3].name")));

        assertThat(count("product")).isZero();
        assertThat(count("product_attribute")).isZero();
    }

    @Test
    void priceForAProductThatIsNotPaymentIsRejectedWith422() throws Exception {
        createProduct("""
                {"productId": "SRV_SCREEN_REPLACEMENT", "name": "Screen replacement", "productType": "SERVICE"}
                """).andExpect(status().isCreated());

        addPrice("SRV_SCREEN_REPLACEMENT", "MONTHLY", "99.00", null, JAN_1, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("NOT_PAYMENT_PRODUCT"));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void everyPriceRuleViolationIsListedTogether() throws Exception {
        createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION"}
                """).andExpect(status().isCreated());

        addPrice("SPEC_IPHONE_17_BLUE", "ONE_TIME", "79900.00", 12, JAN_20, JAN_1)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder(
                        "NOT_PAYMENT_PRODUCT", "ONE_TIME_WITH_INSTALLMENTS", "VALID_TO_NOT_AFTER_VALID_FROM")));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void priceForAnUnknownProductIsRejectedWith404() throws Exception {
        addPrice("PO_MISSING", "MONTHLY", "7000.00", 12, JAN_1, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_PRODUCT"));

        assertThat(count("product_price")).isZero();
    }

    /** The table in section 9 of the design document, built through the API. */
    @Test
    void section9SaleClosesTheOpenPriceAndTheRegularPriceResumesAfterIt() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validTo").isEmpty())
                .andExpect(jsonPath("$.id").doesNotExist());
        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("PO_12_IPHONE_17"))
                .andExpect(jsonPath("$.amount").value(6300.00))
                .andExpect(jsonPath("$.validFrom").value("2027-01-15T10:00:00Z"))
                .andExpect(jsonPath("$.validTo").value("2027-01-20T00:00:00Z"));
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_20, null)
                .andExpect(status().isCreated());

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("7000.00"), JAN_1, JAN_15_10H),
                new PriceRow(new BigDecimal("6300.00"), JAN_15_10H, JAN_20),
                new PriceRow(new BigDecimal("7000.00"), JAN_20, null));
        assertThat(jdbc.queryForList("SELECT DISTINCT created_by FROM product_price", String.class))
                .containsExactly(AdminProductService.CREATED_BY);
        assertThat(jdbc.queryForList(
                "SELECT DISTINCT charge_type || ' ' || currency || ' ' || installments FROM product_price",
                String.class)).containsExactly("MONTHLY INR 12");
    }

    @Test
    void openEndedVersionThatStartsLaterClosesTheOpenPrice() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7500.00", 12, JAN_20, null).andExpect(status().isCreated());

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("7000.00"), JAN_1, JAN_20),
                new PriceRow(new BigDecimal("7500.00"), JAN_20, null));
    }

    @ParameterizedTest(name = "starting {0}")
    @CsvSource({
            "2027-01-01T00:00:00Z, ",                       // at the open price's validFrom, open-ended
            "2027-01-01T00:00:00Z, 2027-01-10T00:00:00Z",   // at the open price's validFrom, bounded
            "2026-12-01T00:00:00Z, ",                       // before it, open-ended
            "2026-12-01T00:00:00Z, 2027-01-10T00:00:00Z",   // before it, ending inside it
    })
    void versionStartingAtOrBeforeTheOpenPriceIsRejectedWith409AndNothingChanges(Instant validFrom,
            Instant validTo) throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, validFrom, validTo)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_OVERLAP"));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(new PriceRow(new BigDecimal("7000.00"), JAN_1, null));
    }

    @Test
    void boundedVersionBeforeTheOpenPriceThatOverlapsNothingIsAddedAndLeavesItAlone() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_20, null).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, JAN_1, JAN_15_10H).andExpect(status().isCreated());

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("6300.00"), JAN_1, JAN_15_10H),
                new PriceRow(new BigDecimal("7000.00"), JAN_20, null));
    }

    @ParameterizedTest(name = "{0} to {1}")
    @CsvSource({
            "2027-01-18T00:00:00Z, 2027-01-25T00:00:00Z",   // starts inside the sale
            "2027-01-18T00:00:00Z, ",                       // starts inside the sale, open-ended
            "2027-01-14T00:00:00Z, 2027-01-16T00:00:00Z",   // starts in the closed 7000 version
    })
    void versionOverlappingABoundedPriceIsRejectedWith409AndNothingChanges(Instant validFrom, Instant validTo)
            throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());
        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, JAN_15_10H, JAN_20).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", "MONTHLY", "6500.00", 12, validFrom, validTo)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_OVERLAP"));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("7000.00"), JAN_1, JAN_15_10H),
                new PriceRow(new BigDecimal("6300.00"), JAN_15_10H, JAN_20));
    }

    /** Each input would break a CHECK on product_price; it is rejected before reaching the database. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "one-time with installments,  ONE_TIME, 79900.00, 1,    2027-01-20T00:00:00Z, , 422, ONE_TIME_WITH_INSTALLMENTS",
            "zero installments,           MONTHLY,  7000.00,  0,    2027-01-20T00:00:00Z, , 400, INVALID_FIELD",
            "negative installments,       MONTHLY,  7000.00,  -12,  2027-01-20T00:00:00Z, , 400, INVALID_FIELD",
            "validTo equal to validFrom,  MONTHLY,  7000.00,  12,   2027-01-20T00:00:00Z, 2027-01-20T00:00:00Z, 422, VALID_TO_NOT_AFTER_VALID_FROM",
            "validTo before validFrom,    MONTHLY,  7000.00,  12,   2027-01-20T00:00:00Z, 2027-01-19T00:00:00Z, 422, VALID_TO_NOT_AFTER_VALID_FROM",
            "negative amount,             MONTHLY,  -1.00,    12,   2027-01-20T00:00:00Z, , 400, INVALID_FIELD",
    })
    void priceBreakingAProductPriceCheckIsRejectedAndNothingChanges(String description, String chargeType,
            String amount, Integer installments, Instant validFrom, Instant validTo, int expectedStatus, String rule)
            throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", chargeType, amount, installments, validFrom, validTo)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value(rule));

        // The open price was not closed either.
        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(new PriceRow(new BigDecimal("7000.00"), JAN_1, null));
    }

    /** timestamptz keeps microseconds, so these instants would be stored equal to validFrom. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "validTo 400ns after validFrom,           2027-01-20T00:00:00Z,        2027-01-20T00:00:00.0000004Z, validTo",
            "validFrom 400ns after the open price,    2027-01-01T00:00:00.0000004Z, ,                            validFrom",
    })
    void instantWithASubMicrosecondPartIsRejectedWith400AndNothingChanges(String description, Instant validFrom,
            Instant validTo, String field) throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());

        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, validFrom, validTo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value(field));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(new PriceRow(new BigDecimal("7000.00"), JAN_1, null));
    }

    @Test
    void validFromBeforeNowIsRejectedWith422AndNothingIsStored() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, NOW.minusNanos(1_000), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("VALID_FROM_IN_PAST"))
                .andExpect(jsonPath("$.violations[0].field").value("validFrom"));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void validFromEqualToNowIsAccepted() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, NOW, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2026-11-01T00:00:00Z"));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(new PriceRow(new BigDecimal("7000.00"), NOW, null));
    }

    @Test
    void omittedValidFromStartsTheVersionNowInWholeMicroseconds() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        CLOCK.setInstant(Instant.parse("2026-11-01T09:30:00.123456789Z"));
        Instant nowInMicros = Instant.parse("2026-11-01T09:30:00.123456Z");

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, null, JAN_1)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2026-11-01T09:30:00.123456Z"))
                .andExpect(jsonPath("$.validTo").value("2027-01-01T00:00:00Z"));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("7000.00"), nowInMicros, JAN_1));
    }

    @Test
    void omittedValidFromClosesTheOpenPriceNow() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");
        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, JAN_1, null).andExpect(status().isCreated());
        CLOCK.setInstant(JAN_15_10H);

        addPrice("PO_12_IPHONE_17", "MONTHLY", "6300.00", 12, null, JAN_20)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2027-01-15T10:00:00Z"));

        assertThat(priceRows("PO_12_IPHONE_17")).containsExactly(
                new PriceRow(new BigDecimal("7000.00"), JAN_1, JAN_15_10H),
                new PriceRow(new BigDecimal("6300.00"), JAN_15_10H, JAN_20));
    }

    @Test
    void omittedValidFromStillNeedsValidToAfterNow() throws Exception {
        createPaymentProduct("PO_12_IPHONE_17");

        addPrice("PO_12_IPHONE_17", "MONTHLY", "7000.00", 12, null, NOW)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("VALID_TO_NOT_AFTER_VALID_FROM"));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void validFromInThePastIsListedTogetherWithTheOtherPriceRules() throws Exception {
        createProduct("""
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION"}
                """).andExpect(status().isCreated());

        addPrice("SPEC_IPHONE_17_BLUE", "ONE_TIME", "79900.00", 12, NOW.minusSeconds(60), NOW.minusSeconds(120))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("NOT_PAYMENT_PRODUCT",
                        "ONE_TIME_WITH_INSTALLMENTS", "VALID_FROM_IN_PAST", "VALID_TO_NOT_AFTER_VALID_FROM")));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void zeroAmountAndOneTimeChargesAreAccepted() throws Exception {
        createPaymentProduct("PO_OTC_IPHONE_17");

        addPrice("PO_OTC_IPHONE_17", "ONE_TIME", "0", null, JAN_1, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chargeType").value("ONE_TIME"))
                .andExpect(jsonPath("$.amount").value(0))
                .andExpect(jsonPath("$.installments").isEmpty());

        assertThat(priceRows("PO_OTC_IPHONE_17")).containsExactly(new PriceRow(new BigDecimal("0.00"), JAN_1, null));
    }

    private record PriceRow(BigDecimal amount, Instant validFrom, Instant validTo) {
    }

    private List<PriceRow> priceRows(String productId) {
        return jdbc.query("SELECT amount, valid_from, valid_to FROM product_price WHERE product_id = ? ORDER BY valid_from",
                (rs, i) -> new PriceRow(rs.getBigDecimal("amount"), toInstant(rs.getTimestamp("valid_from")),
                        toInstant(rs.getTimestamp("valid_to"))),
                productId);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private void createPaymentProduct(String productId) throws Exception {
        createProduct("{\"productId\": \"" + productId + "\", \"name\": \"Payment option\", \"productType\": \"PAYMENT\"}")
                .andExpect(status().isCreated());
    }

    private ResultActions createProduct(String body) throws Exception {
        return mockMvc.perform(post("/admin/products").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** A null {@code validFrom} leaves the field out of the request. */
    private ResultActions addPrice(String productId, String chargeType, String amount, Integer installments,
            Instant validFrom, Instant validTo) throws Exception {
        String body = """
                {"chargeType": "%s", "amount": %s, "currency": "INR", "installments": %s,
                 %s"validTo": %s}
                """.formatted(chargeType, amount, installments,
                validFrom == null ? "" : "\"validFrom\": \"" + validFrom + "\", ",
                validTo == null ? "null" : "\"" + validTo + "\"");
        return mockMvc.perform(post("/admin/products/{productId}/prices", productId)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
