package com.catalog_service.demo.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * The price admin API end to end against Postgres 17 (docs/catalog-redesign.md, sections 8 and 9).
 * Expectations come from the design document's worked example and from the product_price
 * constraints; stored rows are read back with plain SQL, and the price in effect at an instant
 * through {@link ProductPriceRepository#findInEffect}, which has no endpoint yet. Products and
 * their charges come only from releases, so each test inserts its products into one release, and
 * the first price row of each charge, with plain SQL; the API then adds versions to those charges.
 *
 * <p>The service's clock is replaced by {@link #CLOCK}, set to {@link #NOW} before each test. NOW
 * is before every fixed date used here, so those dates stay in the future (a price version may
 * not start in the past) whatever the real date is.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AdminProductsIntegrationTest {

    private static final String PO_12 = "PO_12_IPHONE_17";
    private static final String CHG_12 = "CHG_12_IPHONE_17";
    /** The terms of CHG_12 in a request: 12 monthly payments in INR. */
    private static final String MONTHLY_12 = charge(CHG_12, "RECURRING", "MONTH", 1, 12, null, "INR");
    private static final Instant JAN_1 = Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant JAN_15 = Instant.parse("2027-01-15T00:00:00Z");
    private static final Instant JAN_15_10H = Instant.parse("2027-01-15T10:00:00Z");
    private static final Instant JAN_20 = Instant.parse("2027-01-20T00:00:00Z");
    private static final Instant FEB_1 = Instant.parse("2027-02-01T00:00:00Z");
    private static final Instant FEB_5 = Instant.parse("2027-02-05T00:00:00Z");
    private static final Instant FEB_7 = Instant.parse("2027-02-07T00:00:00Z");
    private static final Instant FEB_10 = Instant.parse("2027-02-10T00:00:00Z");
    private static final Instant FEB_12 = Instant.parse("2027-02-12T00:00:00Z");
    private static final Instant MAR_1 = Instant.parse("2027-03-01T00:00:00Z");
    private static final Instant MAR_2 = Instant.parse("2027-03-02T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final MutableClock CLOCK = new MutableClock(NOW);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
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
                TRUNCATE product_price, product_attribute, bundle_product, package_bundle,
                         product, bundle, package, release RESTART IDENTITY
                """);
        jdbc.update("""
                INSERT INTO release (release_id, release_number, file_name, created_by)
                VALUES ('1.0', 0, 'release-1.0.xlsx', 'test')
                """);
    }

    @Test
    void priceForAProductThatIsNotPaymentIsRejectedWith422() throws Exception {
        insertProduct("SRV_SCREEN_REPLACEMENT", "SERVICE");

        // A product that isn't PAYMENT has no charges either, so both rules are reported.
        addPrice("SRV_SCREEN_REPLACEMENT", "99.00", JAN_1, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder(
                        "NOT_PAYMENT_PRODUCT", "UNKNOWN_CHARGE")));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void everyPriceRuleViolationIsListedTogether() throws Exception {
        insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");

        addPrice("SPEC_IPHONE_17_BLUE", charge("CHG_SPEC", "ONE_TIME", null, null, 12, null, "INR"), "79900.00",
                JAN_20, JAN_1)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("NOT_PAYMENT_PRODUCT",
                        "INVALID_CHARGE_TERMS", "UNKNOWN_CHARGE", "VALID_TO_NOT_AFTER_VALID_FROM")));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void priceForAnUnknownProductIsRejectedWith404() throws Exception {
        addPrice("PO_MISSING", "7000.00", JAN_1, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_PRODUCT"));

        assertThat(count("product_price")).isZero();
    }

    /**
     * The worked example of section 9: a sale is laid over the regular price without changing it,
     * so the regular price is in effect again when the sale ends, with no third row.
     */
    @Test
    void saleLeavesTheRegularPriceUntouchedAndTheRegularPriceIsInEffectAgainAfterIt() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);

        addPrice(PO_12, "6300.00", FEB_1, FEB_10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.productId").value(PO_12))
                .andExpect(jsonPath("$.chargeId").value(CHG_12))
                .andExpect(jsonPath("$.chargeType").value("RECURRING"))
                .andExpect(jsonPath("$.period").value("MONTH"))
                .andExpect(jsonPath("$.periodLength").value(1))
                .andExpect(jsonPath("$.paymentCount").value(12))
                .andExpect(jsonPath("$.usageUnit").isEmpty())
                .andExpect(jsonPath("$.amount").value(6300.00))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.validFrom").value("2027-02-01T00:00:00Z"))
                .andExpect(jsonPath("$.validTo").value("2027-02-10T00:00:00Z"))
                .andExpect(jsonPath("$.warnings", hasSize(0)))
                .andExpect(jsonPath("$.installments").doesNotExist())
                .andExpect(jsonPath("$.id").doesNotExist());

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, null),
                sale("6300.00", FEB_1, FEB_10));
        assertThat(amountInEffect(PO_12, CHG_12, JAN_20)).isEqualTo("7000.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_1)).isEqualTo("6300.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_5)).isEqualTo("6300.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_10)).isEqualTo("7000.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_12)).isEqualTo("7000.00");
        assertThat(jdbc.queryForList("SELECT created_by FROM product_price WHERE price_kind = 'SALE'", String.class))
                .containsExactly(AdminProductService.CREATED_BY);
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT concat_ws(' ', charge_id, charge_type, period, period_length, payment_count,
                                          usage_unit, currency)
                FROM product_price
                """, String.class)).containsExactly("CHG_12_IPHONE_17 RECURRING MONTH 1 12 INR");
    }

    @Test
    void regularChangeDuringASaleClosesTheRegularPriceAndLeavesTheSaleAlone() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);
        addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());

        addPrice(PO_12, "7500.00", FEB_5, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("REGULAR"))
                .andExpect(jsonPath("$.validTo").isEmpty())
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, FEB_5),
                sale("6300.00", FEB_1, FEB_10),
                regular("7500.00", FEB_5, null));
        assertThat(amountInEffect(PO_12, CHG_12, FEB_7)).isEqualTo("6300.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_12)).isEqualTo("7500.00");
    }

    @ParameterizedTest(name = "regular change added {0} the sale")
    @ValueSource(strings = { "before", "after" })
    void regularChangeScheduledAfterASaleTakesOverWhenItStarts(String order) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);
        if (order.equals("before")) {
            addPrice(PO_12, "7500.00", MAR_1, null).andExpect(status().isCreated());
            addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());
        } else {
            addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());
            addPrice(PO_12, "7500.00", MAR_1, null).andExpect(status().isCreated());
        }

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, MAR_1),
                sale("6300.00", FEB_1, FEB_10),
                regular("7500.00", MAR_1, null));
        assertThat(amountInEffect(PO_12, CHG_12, FEB_5)).isEqualTo("6300.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_12)).isEqualTo("7000.00");
        assertThat(amountInEffect(PO_12, CHG_12, MAR_2)).isEqualTo("7500.00");
    }

    @ParameterizedTest(name = "{0} to {1}")
    @CsvSource({
            "2027-01-25T00:00:00Z, 2027-02-05T00:00:00Z",   // ends inside the stored sale
            "2027-02-05T00:00:00Z, 2027-02-20T00:00:00Z",   // starts inside it
            "2027-02-03T00:00:00Z, 2027-02-07T00:00:00Z",   // lies inside it
            "2027-01-25T00:00:00Z, 2027-02-20T00:00:00Z",   // contains it
            "2027-02-01T00:00:00Z, 2027-02-10T00:00:00Z",   // the same period
    })
    void saleOverlappingAnotherSaleIsRejectedWith409SaleOverlapAndNothingChanges(Instant validFrom,
            Instant validTo) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);
        addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());

        addPrice(PO_12, "6000.00", validFrom, validTo)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("SALE_OVERLAP"));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, null),
                sale("6300.00", FEB_1, FEB_10));
    }

    @Test
    void salesWhereOneEndsWhenTheNextStartsAreAccepted() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);
        addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());

        addPrice(PO_12, "6000.00", FEB_10, FEB_12).andExpect(status().isCreated());
        addPrice(PO_12, "6500.00", JAN_20, FEB_1).andExpect(status().isCreated());

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, null),
                sale("6500.00", JAN_20, FEB_1),
                sale("6300.00", FEB_1, FEB_10),
                sale("6000.00", FEB_10, FEB_12));
        assertThat(amountInEffect(PO_12, CHG_12, FEB_1)).isEqualTo("6300.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_10)).isEqualTo("6000.00");
        assertThat(amountInEffect(PO_12, CHG_12, FEB_12)).isEqualTo("7000.00");
    }

    @ParameterizedTest(name = "{0} to {1}")
    @CsvSource({
            "2027-01-01T00:00:00Z, 2027-01-10T00:00:00Z",   // starts with the regular price
            "2026-12-01T00:00:00Z, 2027-01-10T00:00:00Z",   // starts before it, ends inside it
    })
    void saleOverlappingTheRegularPriceIsAcceptedAndLeavesItUntouched(Instant validFrom, Instant validTo)
            throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "6300.00", validFrom, validTo)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(priceRows(PO_12)).containsExactlyInAnyOrder(
                regular("7000.00", JAN_1, null),
                sale("6300.00", validFrom, validTo));
        assertThat(amountInEffect(PO_12, CHG_12, validTo)).isEqualTo("7000.00");
    }

    @ParameterizedTest(name = "starting {0}")
    @ValueSource(strings = {
            "2027-01-01T00:00:00Z",   // at the open regular price's validFrom
            "2026-12-01T00:00:00Z",   // before it
    })
    void regularPriceStartingAtOrBeforeTheOpenRegularPriceIsRejectedWith409PriceOverlapAndNothingChanges(
            Instant validFrom) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "6300.00", validFrom, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_OVERLAP"));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void regularPriceOverlappingAClosedRegularVersionIsRejectedWith409PriceOverlapEvenDuringASale()
            throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        addPrice(PO_12, "7500.00", FEB_1, null).andExpect(status().isCreated());
        addPrice(PO_12, "6300.00", JAN_15_10H, JAN_20).andExpect(status().isCreated());

        // The open regular version starts after JAN_20, so it is not closed; the new one would
        // overlap both regular versions.
        addPrice(PO_12, "6900.00", JAN_20, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_OVERLAP"));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_1, FEB_1),
                sale("6300.00", JAN_15_10H, JAN_20),
                regular("7500.00", FEB_1, null));
    }

    @Test
    void saleBreakingABusinessRuleIsRejectedWith422EvenWhenItAlsoOverlapsASale() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_15, null);
        addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());

        addPrice(PO_12, charge(CHG_12, "RECURRING", "MONTH", 1, 12, "GB", "INR"), "6000.00", FEB_5, FEB_12)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_CHARGE_TERMS"));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_15, null),
                sale("6300.00", FEB_1, FEB_10));
    }

    @ParameterizedTest(name = "regular price from {0}")
    @CsvSource(nullValues = "none", value = {
            "none",                    // no regular price at all
            "2027-03-01T00:00:00Z",    // the regular price starts after the sale ends
    })
    void saleWithNoRegularPriceInEffectAtItsEndIsStoredWithANoRegularPriceAfterSaleWarning(Instant regularFrom)
            throws Exception {
        insertProduct(PO_12, "PAYMENT");
        if (regularFrom != null) {
            insertMonthlyPrice(PO_12, "7000.00", regularFrom, null);
        } else {
            // The charge exists, but its release gave it only an earlier sale.
            insertMonthlyPrice(PO_12, "6500.00", JAN_1, JAN_15);
        }

        addPrice(PO_12, "6300.00", FEB_1, FEB_10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("NO_REGULAR_PRICE_AFTER_SALE"))
                .andExpect(jsonPath("$.warnings[0].field").value("validTo"))
                .andExpect(jsonPath("$.warnings[0].message").isNotEmpty());

        assertThat(priceRows(PO_12)).contains(sale("6300.00", FEB_1, FEB_10));
        assertThat(prices.findInEffect(PO_12, CHG_12, FEB_10)).isEmpty();
    }

    @ParameterizedTest(name = "regular price from {0}")
    @ValueSource(strings = {
            "2027-01-15T00:00:00Z",   // before the sale, still open at its end
            "2027-02-05T00:00:00Z",   // starts during the sale
            "2027-02-10T00:00:00Z",   // starts exactly when the sale ends
    })
    void saleWithARegularPriceInEffectAtItsEndHasNoWarning(Instant regularFrom) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", regularFrom, null);

        addPrice(PO_12, "6300.00", FEB_1, FEB_10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(amountInEffect(PO_12, CHG_12, FEB_10)).isEqualTo("7000.00");
    }

    @Test
    void openEndedVersionThatStartsLaterClosesTheOpenRegularPrice() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "7500.00", JAN_20, null).andExpect(status().isCreated());

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_1, JAN_20),
                regular("7500.00", JAN_20, null));
    }

    /** Each input would break a CHECK on product_price; it is rejected before reaching the database. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "one-time with a payment count, ONE_TIME,  ,      ,   12,  79900.00, 2027-01-20T00:00:00Z, ,                     422, INVALID_CHARGE_TERMS",
            "zero payment count,            RECURRING, MONTH, 1,  0,   7000.00,  2027-01-20T00:00:00Z, ,                     400, INVALID_FIELD",
            "negative payment count,        RECURRING, MONTH, 1,  -12, 7000.00,  2027-01-20T00:00:00Z, ,                     400, INVALID_FIELD",
            "zero period length,            RECURRING, MONTH, 0,  12,  7000.00,  2027-01-20T00:00:00Z, ,                     400, INVALID_FIELD",
            "validTo equal to validFrom,    RECURRING, MONTH, 1,  12,  7000.00,  2027-01-20T00:00:00Z, 2027-01-20T00:00:00Z, 422, VALID_TO_NOT_AFTER_VALID_FROM",
            "validTo before validFrom,      RECURRING, MONTH, 1,  12,  7000.00,  2027-01-20T00:00:00Z, 2027-01-19T00:00:00Z, 422, VALID_TO_NOT_AFTER_VALID_FROM",
            "negative amount,               RECURRING, MONTH, 1,  12,  -1.00,    2027-01-20T00:00:00Z, ,                     400, INVALID_FIELD",
    })
    void priceBreakingAProductPriceCheckIsRejectedAndNothingChanges(String description, String chargeType,
            String period, Integer periodLength, Integer paymentCount, String amount, Instant validFrom,
            Instant validTo, int expectedStatus, String rule) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, charge(CHG_12, chargeType, period, periodLength, paymentCount, null, "INR"), amount,
                validFrom, validTo)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value(rule));

        // The open price was not closed either.
        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    /** timestamptz keeps microseconds, so these instants would be stored equal to validFrom. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "validTo 400ns after validFrom,           2027-01-20T00:00:00Z,        2027-01-20T00:00:00.0000004Z, validTo",
            "validFrom 400ns after the open price,    2027-01-01T00:00:00.0000004Z, ,                            validFrom",
    })
    void instantWithASubMicrosecondPartIsRejectedWith400AndNothingChanges(String description, Instant validFrom,
            Instant validTo, String field) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "6300.00", validFrom, validTo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value(field));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void validFromBeforeNowIsRejectedWith422AndNothingIsStored() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "7000.00", NOW.minusNanos(1_000), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("VALID_FROM_IN_PAST"))
                .andExpect(jsonPath("$.violations[0].field").value("validFrom"));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void validFromEqualToNowIsAccepted() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "6300.00", NOW, JAN_1)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2026-11-01T00:00:00Z"));

        assertThat(priceRows(PO_12)).containsExactly(
                sale("6300.00", NOW, JAN_1),
                regular("7000.00", JAN_1, null));
    }

    @Test
    void omittedValidFromStartsTheVersionNowInWholeMicroseconds() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        CLOCK.setInstant(Instant.parse("2026-11-01T09:30:00.123456789Z"));
        Instant nowInMicros = Instant.parse("2026-11-01T09:30:00.123456Z");

        addPrice(PO_12, "6300.00", null, JAN_1)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.validFrom").value("2026-11-01T09:30:00.123456Z"))
                .andExpect(jsonPath("$.validTo").value("2027-01-01T00:00:00Z"));

        assertThat(priceRows(PO_12)).containsExactly(
                sale("6300.00", nowInMicros, JAN_1),
                regular("7000.00", JAN_1, null));
    }

    @Test
    void omittedValidFromClosesTheOpenRegularPriceNow() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        CLOCK.setInstant(JAN_15_10H);

        addPrice(PO_12, "7500.00", null, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2027-01-15T10:00:00Z"));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_1, JAN_15_10H),
                regular("7500.00", JAN_15_10H, null));
    }

    @Test
    void omittedValidFromStartsASaleNowAndLeavesTheRegularPriceOpen() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        CLOCK.setInstant(JAN_15_10H);

        addPrice(PO_12, "6300.00", null, JAN_20)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.validFrom").value("2027-01-15T10:00:00Z"))
                .andExpect(jsonPath("$.validTo").value("2027-01-20T00:00:00Z"));

        assertThat(priceRows(PO_12)).containsExactly(
                regular("7000.00", JAN_1, null),
                sale("6300.00", JAN_15_10H, JAN_20));
    }

    @Test
    void omittedValidFromStillNeedsValidToAfterNow() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, "6300.00", null, NOW)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("VALID_TO_NOT_AFTER_VALID_FROM"));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void validFromInThePastIsListedTogetherWithTheOtherPriceRules() throws Exception {
        insertProduct("SPEC_IPHONE_17_BLUE", "SPECIFICATION");

        addPrice("SPEC_IPHONE_17_BLUE", charge("CHG_SPEC", "ONE_TIME", null, null, 12, null, "INR"), "79900.00",
                NOW.minusSeconds(60), NOW.minusSeconds(120))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("NOT_PAYMENT_PRODUCT",
                        "INVALID_CHARGE_TERMS", "UNKNOWN_CHARGE", "VALID_FROM_IN_PAST",
                        "VALID_TO_NOT_AFTER_VALID_FROM")));

        assertThat(count("product_price")).isZero();
    }

    @Test
    void zeroAmountAndOneTimeChargesAreAccepted() throws Exception {
        insertProduct("PO_OTC_IPHONE_17", "PAYMENT");
        insertPrice("PO_OTC_IPHONE_17", "CHG_OTC_IPHONE_17", "ONE_TIME", null, null, null, null, "79900.00", JAN_1,
                null);

        addPrice("PO_OTC_IPHONE_17", charge("CHG_OTC_IPHONE_17", "ONE_TIME", null, null, null, null, "INR"), "0",
                FEB_1, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chargeType").value("ONE_TIME"))
                .andExpect(jsonPath("$.amount").value(0))
                .andExpect(jsonPath("$.period").isEmpty())
                .andExpect(jsonPath("$.periodLength").isEmpty())
                .andExpect(jsonPath("$.paymentCount").isEmpty())
                .andExpect(jsonPath("$.usageUnit").isEmpty());

        assertThat(priceRows("PO_OTC_IPHONE_17")).containsExactly(
                regular("79900.00", JAN_1, FEB_1),
                regular("0.00", FEB_1, null));
    }

    @Test
    void priceVersionOfAUsageChargeKeepsItsUnit() throws Exception {
        insertProduct("PO_DATA", "PAYMENT");
        insertPrice("PO_DATA", "CHG_DATA", "USAGE", null, null, null, "GB", "10.00", JAN_1, null);

        addPrice("PO_DATA", charge("CHG_DATA", "USAGE", null, null, null, "GB", "INR"), "15.00", FEB_1, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("PO_DATA"))
                .andExpect(jsonPath("$.chargeId").value("CHG_DATA"))
                .andExpect(jsonPath("$.kind").value("REGULAR"))
                .andExpect(jsonPath("$.chargeType").value("USAGE"))
                .andExpect(jsonPath("$.usageUnit").value("GB"))
                .andExpect(jsonPath("$.period").isEmpty())
                .andExpect(jsonPath("$.periodLength").isEmpty())
                .andExpect(jsonPath("$.paymentCount").isEmpty())
                .andExpect(jsonPath("$.amount").value(15.00))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.validFrom").value("2027-02-01T00:00:00Z"))
                .andExpect(jsonPath("$.validTo").isEmpty())
                .andExpect(jsonPath("$.warnings", hasSize(0)));

        assertThat(priceRows("PO_DATA")).containsExactly(
                regular("10.00", JAN_1, FEB_1),
                regular("15.00", FEB_1, null));
        assertThat(jdbc.queryForList("""
                SELECT concat_ws(' ', charge_id, charge_type, period, period_length, payment_count, usage_unit,
                                 currency)
                FROM product_price WHERE valid_from = ?
                """, String.class, utc(FEB_1))).containsExactly("CHG_DATA USAGE GB INR");
    }

    /** The checks of product_price that tie the terms to the charge type (section 5). */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "recurring without a period,        RECURRING, ,      1, 12, ,    period",
            "recurring without a period length, RECURRING, MONTH,  , 12, ,    periodLength",
            "recurring with a usage unit,       RECURRING, MONTH, 1, 12, GB,  usageUnit",
            "one-time with a period,            ONE_TIME,  MONTH,  ,   , ,    period",
            "one-time with a period length,     ONE_TIME,  ,      1,   , ,    periodLength",
            "one-time with a payment count,     ONE_TIME,  ,       , 12, ,    paymentCount",
            "one-time with a usage unit,        ONE_TIME,  ,       ,   , MB,  usageUnit",
            "usage without a usage unit,        USAGE,     ,       ,   , ,    usageUnit",
            "usage with a period,               USAGE,     DAY,    ,   , GB,  period",
            "usage with a payment count,        USAGE,     ,       , 12, GB,  paymentCount",
    })
    void chargeTermsThatDoNotFitTheChargeTypeAreRejectedWith422InvalidChargeTerms(String description,
            String chargeType, String period, Integer periodLength, Integer paymentCount, String usageUnit,
            String field) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, charge(CHG_12, chargeType, period, periodLength, paymentCount, usageUnit, "INR"), "7500.00",
                FEB_1, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_CHARGE_TERMS"))
                .andExpect(jsonPath("$.violations[0].field").value(field))
                .andExpect(jsonPath("$.violations[0].message").isNotEmpty());

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void everyChargeTermThatDoesNotFitTheChargeTypeIsListed() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, charge(CHG_12, "ONE_TIME", "WEEK", 2, 12, "SMS", "INR"), "7500.00", FEB_1, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations[*].rule").value(everyItem(is("INVALID_CHARGE_TERMS"))))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder(
                        "period", "periodLength", "paymentCount", "usageUnit")));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    /** A product's charges come only from the release that creates it; the API never adds one. */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "CHG_NEW",            // no product has it
            "CHG_24_IPHONE_17",   // another product's charge
    })
    void priceForAChargeTheProductDoesNotHaveIsRejectedWith422UnknownCharge(String chargeId) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        insertProduct("PO_24_IPHONE_17", "PAYMENT");
        insertPrice("PO_24_IPHONE_17", "CHG_24_IPHONE_17", "RECURRING", "MONTH", 1, 24, null, "3700.00", JAN_1, null);

        addPrice(PO_12, charge(chargeId, "RECURRING", "MONTH", 1, 24, null, "INR"), "3500.00", FEB_1, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_CHARGE"))
                .andExpect(jsonPath("$.violations[0].field").value("chargeId"));

        assertThat(count("product_price")).isEqualTo(2);
        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    /** Section 9: a new version keeps the charge's terms and changes only the amount and dates. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "another period,        RECURRING, WEEK,  1, 12, ,   INR, period",
            "another period length, RECURRING, MONTH, 3, 12, ,   INR, periodLength",
            "another payment count, RECURRING, MONTH, 1, 24, ,   INR, paymentCount",
            "no payment count,      RECURRING, MONTH, 1,   , ,   INR, paymentCount",
            "another currency,      RECURRING, MONTH, 1, 12, ,   USD, currency",
            "one-time,              ONE_TIME,  ,       ,   , ,   INR, chargeType period periodLength paymentCount",
            "usage,                 USAGE,     ,       ,   , GB, INR, chargeType period periodLength paymentCount usageUnit",
    })
    void priceWhoseTermsDifferFromTheChargeIsRejectedWith409ChargeTermsDiffer(String description,
            String chargeType, String period, Integer periodLength, Integer paymentCount, String usageUnit,
            String currency, String fields) throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, charge(CHG_12, chargeType, period, periodLength, paymentCount, usageUnit, currency),
                "7500.00", FEB_1, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.violations[*].rule").value(everyItem(is("CHARGE_TERMS_DIFFER"))))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder(fields.split(" "))));

        // The open regular price was not closed either.
        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void priceBreakingABusinessRuleIsRejectedWith422EvenWhenItsTermsDifferFromTheCharge() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);

        addPrice(PO_12, charge(CHG_12, "RECURRING", "MONTH", 1, 24, null, "USD"), "7500.00",
                NOW.minusSeconds(60), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("VALID_FROM_IN_PAST"));

        assertThat(priceRows(PO_12)).containsExactly(regular("7000.00", JAN_1, null));
    }

    @Test
    void regularPriceClosesOnlyTheOpenRegularPriceOfItsOwnCharge() throws Exception {
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        insertPrice(PO_12, "CHG_ACTIVATION", "ONE_TIME", null, null, null, null, "499.00", JAN_1, null);

        addPrice(PO_12, "7500.00", FEB_1, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chargeId").value(CHG_12));

        assertThat(priceRows(PO_12, CHG_12)).containsExactly(
                regular("7000.00", JAN_1, FEB_1),
                regular("7500.00", FEB_1, null));
        assertThat(priceRows(PO_12, "CHG_ACTIVATION")).containsExactly(regular("499.00", JAN_1, null));
        assertThat(amountInEffect(PO_12, CHG_12, FEB_5)).isEqualTo("7500.00");
        assertThat(amountInEffect(PO_12, "CHG_ACTIVATION", FEB_5)).isEqualTo("499.00");
    }

    @Test
    void salesOverlapOnlyWithinOneCharge() throws Exception {
        String activation = charge("CHG_ACTIVATION", "ONE_TIME", null, null, null, null, "INR");
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        insertPrice(PO_12, "CHG_ACTIVATION", "ONE_TIME", null, null, null, null, "499.00", JAN_1, null);
        addPrice(PO_12, "6300.00", FEB_1, FEB_10).andExpect(status().isCreated());

        addPrice(PO_12, activation, "0.00", FEB_1, FEB_10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"));
        addPrice(PO_12, activation, "99.00", FEB_5, FEB_12)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("SALE_OVERLAP"));

        assertThat(priceRows(PO_12, CHG_12)).containsExactly(
                regular("7000.00", JAN_1, null),
                sale("6300.00", FEB_1, FEB_10));
        assertThat(priceRows(PO_12, "CHG_ACTIVATION")).containsExactly(
                regular("499.00", JAN_1, null),
                sale("0.00", FEB_1, FEB_10));
    }

    @Test
    void saleWithNoRegularPriceOfItsChargeAtItsEndGetsTheWarningEvenWhenAnotherChargeHasOne() throws Exception {
        String insurance = charge("CHG_INS", "RECURRING", "MONTH", 1, null, null, "INR");
        insertProduct(PO_12, "PAYMENT");
        insertMonthlyPrice(PO_12, "7000.00", JAN_1, null);
        insertPrice(PO_12, "CHG_INS", "RECURRING", "MONTH", 1, null, null, "299.00", MAR_1, null);

        addPrice(PO_12, insurance, "199.00", FEB_1, FEB_10)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("NO_REGULAR_PRICE_AFTER_SALE"));

        assertThat(amountInEffect(PO_12, CHG_12, FEB_10)).isEqualTo("7000.00");
        assertThat(amountInEffect(PO_12, "CHG_INS", FEB_10)).isNull();
    }

    private record PriceRow(String kind, BigDecimal amount, Instant validFrom, Instant validTo) {
    }

    private static PriceRow regular(String amount, Instant validFrom, Instant validTo) {
        return new PriceRow("REGULAR", new BigDecimal(amount), validFrom, validTo);
    }

    private static PriceRow sale(String amount, Instant validFrom, Instant validTo) {
        return new PriceRow("SALE", new BigDecimal(amount), validFrom, validTo);
    }

    /** Every price row of the product, of all its charges. */
    private List<PriceRow> priceRows(String productId) {
        return jdbc.query("""
                SELECT price_kind, amount, valid_from, valid_to FROM product_price
                WHERE product_id = ? ORDER BY valid_from, price_kind
                """, this::priceRow, productId);
    }

    private List<PriceRow> priceRows(String productId, String chargeId) {
        return jdbc.query("""
                SELECT price_kind, amount, valid_from, valid_to FROM product_price
                WHERE product_id = ? AND charge_id = ? ORDER BY valid_from, price_kind
                """, this::priceRow, productId, chargeId);
    }

    private PriceRow priceRow(ResultSet rs, int rowNum) throws SQLException {
        return new PriceRow(rs.getString("price_kind"), rs.getBigDecimal("amount"),
                toInstant(rs.getTimestamp("valid_from")), toInstant(rs.getTimestamp("valid_to")));
    }

    /** The amount of the charge's price in effect at {@code at} (section 9), as a plain string such as "7000.00". */
    private String amountInEffect(String productId, String chargeId, Instant at) {
        return prices.findInEffect(productId, chargeId, at).map(price -> price.getAmount().toPlainString())
                .orElse(null);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    /** A product of release 1.0, as an upload would write it. */
    private void insertProduct(String productId, String productType) {
        jdbc.update("INSERT INTO product (product_id, name, product_type, release_id) VALUES (?, ?, ?, '1.0')",
                productId, productId + " name", productType);
    }

    /** A price row of CHG_12 (12 monthly payments in INR), as an upload would write it. */
    private void insertMonthlyPrice(String productId, String amount, Instant validFrom, Instant validTo) {
        insertPrice(productId, CHG_12, "RECURRING", "MONTH", 1, 12, null, amount, validFrom, validTo);
    }

    /** A price row of a charge, as an upload would write it; a {@code validTo} makes it a sale. */
    private void insertPrice(String productId, String chargeId, String chargeType, String period,
            Integer periodLength, Integer paymentCount, String usageUnit, String amount, Instant validFrom,
            Instant validTo) {
        jdbc.update("""
                INSERT INTO product_price
                    (product_id, charge_id, price_kind, charge_type, period, period_length, payment_count, usage_unit,
                     amount, currency, valid_from, valid_to, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'INR', ?, ?, 'test')
                """, productId, chargeId, validTo == null ? "REGULAR" : "SALE", chargeType, period, periodLength,
                paymentCount, usageUnit, new BigDecimal(amount), utc(validFrom), utc(validTo));
    }

    /** The JSON fields of a charge and its terms, for a request body; null terms are left out. */
    private static String charge(String chargeId, String chargeType, String period, Integer periodLength,
            Integer paymentCount, String usageUnit, String currency) {
        List<String> fields = new ArrayList<>();
        fields.add("\"chargeId\": \"" + chargeId + "\"");
        fields.add("\"chargeType\": \"" + chargeType + "\"");
        if (period != null) {
            fields.add("\"period\": \"" + period + "\"");
        }
        if (periodLength != null) {
            fields.add("\"periodLength\": " + periodLength);
        }
        if (paymentCount != null) {
            fields.add("\"paymentCount\": " + paymentCount);
        }
        if (usageUnit != null) {
            fields.add("\"usageUnit\": \"" + usageUnit + "\"");
        }
        fields.add("\"currency\": \"" + currency + "\"");
        return String.join(", ", fields);
    }

    /** A version of CHG_12 with its stored terms. */
    private ResultActions addPrice(String productId, String amount, Instant validFrom, Instant validTo)
            throws Exception {
        return addPrice(productId, MONTHLY_12, amount, validFrom, validTo);
    }

    /** {@code charge} is the output of {@link #charge}; a null {@code validFrom} leaves the field out. */
    private ResultActions addPrice(String productId, String charge, String amount, Instant validFrom,
            Instant validTo) throws Exception {
        String body = """
                {%s, "amount": %s, %s"validTo": %s}
                """.formatted(charge, amount,
                validFrom == null ? "" : "\"validFrom\": \"" + validFrom + "\", ",
                validTo == null ? "null" : "\"" + validTo + "\"");
        return mockMvc.perform(post("/admin/products/{productId}/prices", productId)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
