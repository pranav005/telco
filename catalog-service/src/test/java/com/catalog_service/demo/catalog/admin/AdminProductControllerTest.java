package com.catalog_service.demo.catalog.admin;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;

/**
 * Request validation and status codes of the price admin API, with the service mocked. Every
 * error uses the {@link ApiError} shape.
 */
@WebMvcTest(AdminProductController.class)
class AdminProductControllerTest {

    private static final String VALID_PRICE = """
            {"chargeType": "MONTHLY", "amount": 7000.00, "currency": "INR", "installments": 12,
             "validFrom": "2027-01-01T00:00:00Z"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminProductService service;

    @Test
    void unknownChargeTypeNamesTheAllowedValues() throws Exception {
        postJson("/admin/products/PO_12_IPHONE_17/prices", """
                {"chargeType": "YEARLY", "amount": 1, "currency": "INR"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].message").value("must be one of [ONE_TIME, MONTHLY]"));
    }

    @Test
    void everyInvalidFieldIsListed() throws Exception {
        postJson("/admin/products/PO_12_IPHONE_17/prices", """
                {"currency": "inr", "installments": 0}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder(
                        "chargeType", "amount", "currency", "installments")));
    }

    @Test
    void unreadableJsonIsRejectedWith400() throws Exception {
        postJson("/admin/products/PO_12_IPHONE_17/prices", "{\"chargeType\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[0].rule").value("MALFORMED_JSON"));

        verifyNoInteractions(service);
    }

    /** A client sending the kind it means must learn that the API infers it, not have it silently dropped. */
    @Test
    void aPriceWithAKindFieldIsRejectedWith400UnknownField() throws Exception {
        postJson("/admin/products/PO_12_IPHONE_17/prices", """
                {"kind": "REGULAR", "chargeType": "MONTHLY", "amount": 7000.00, "currency": "INR",
                 "installments": 12, "validFrom": "2027-01-01T00:00:00Z"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value("kind"));

        verifyNoInteractions(service);
    }

    @Test
    void conflictFromTheServiceIsReturnedAs409() throws Exception {
        when(service.addPrice(eq("PO_12_IPHONE_17"), any())).thenThrow(AdminApiException.conflict(
                "Price version overlaps", new Violation("PRICE_OVERLAP", "validFrom", "overlaps")));

        postJson("/admin/products/PO_12_IPHONE_17/prices", VALID_PRICE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Price version overlaps"))
                .andExpect(jsonPath("$.violations[0].rule").value("PRICE_OVERLAP"))
                .andExpect(jsonPath("$.violations[0].field").value("validFrom"));
    }

    @Test
    void businessRuleViolationsFromTheServiceAreReturnedAs422WithEveryViolation() throws Exception {
        when(service.addPrice(eq("PO_12_IPHONE_17"), any())).thenThrow(AdminApiException.unprocessable(
                "breaks rules", List.of(
                        new Violation("NOT_PAYMENT_PRODUCT", null, "not a payment product"),
                        new Violation("VALID_FROM_IN_PAST", "validFrom", "in the past"))));

        postJson("/admin/products/PO_12_IPHONE_17/prices", VALID_PRICE)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE"))
                .andExpect(jsonPath("$.violations", hasSize(2)));
    }

    @Test
    void addPriceReturns201WithTheVersion() throws Exception {
        when(service.addPrice(eq("PO_12_IPHONE_17"), any())).thenReturn(new PriceVersionResponse("PO_12_IPHONE_17",
                PriceKind.REGULAR, ChargeType.MONTHLY, new BigDecimal("7000.00"), "INR", 12,
                Instant.parse("2027-01-01T00:00:00Z"), null, List.of()));

        postJson("/admin/products/PO_12_IPHONE_17/prices", VALID_PRICE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("PO_12_IPHONE_17"))
                .andExpect(jsonPath("$.kind").value("REGULAR"))
                .andExpect(jsonPath("$.amount").value(7000.00))
                .andExpect(jsonPath("$.validFrom").value("2027-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.validTo").isEmpty())
                .andExpect(jsonPath("$.warnings", hasSize(0)))
                .andExpect(jsonPath("$.id").doesNotExist());
    }

    @Test
    void addPriceReturnsWarningsInTheViolationShape() throws Exception {
        when(service.addPrice(eq("PO_12_IPHONE_17"), any())).thenReturn(new PriceVersionResponse("PO_12_IPHONE_17",
                PriceKind.SALE, ChargeType.MONTHLY, new BigDecimal("6300.00"), "INR", 12,
                Instant.parse("2027-02-01T00:00:00Z"), Instant.parse("2027-02-10T00:00:00Z"),
                List.of(new Violation("NO_REGULAR_PRICE_AFTER_SALE", "validTo", "no regular price at the end"))));

        postJson("/admin/products/PO_12_IPHONE_17/prices", """
                {"chargeType": "MONTHLY", "amount": 6300.00, "currency": "INR", "installments": 12,
                 "validFrom": "2027-02-01T00:00:00Z", "validTo": "2027-02-10T00:00:00Z"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("SALE"))
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].rule").value("NO_REGULAR_PRICE_AFTER_SALE"))
                .andExpect(jsonPath("$.warnings[0].field").value("validTo"))
                .andExpect(jsonPath("$.warnings[0].message").value("no regular price at the end"));
    }

    @Test
    void addPriceWithoutValidFromIsPassedToTheServiceWithNoStart() throws Exception {
        when(service.addPrice(eq("PO_12_IPHONE_17"), argThat(request -> request.validFrom() == null)))
                .thenReturn(new PriceVersionResponse("PO_12_IPHONE_17", PriceKind.REGULAR, ChargeType.MONTHLY,
                        new BigDecimal("7000.00"), "INR", 12, Instant.parse("2027-01-01T00:00:00Z"), null, List.of()));

        postJson("/admin/products/PO_12_IPHONE_17/prices", """
                {"chargeType": "MONTHLY", "amount": 7000.00, "currency": "INR", "installments": 12}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validFrom").value("2027-01-01T00:00:00Z"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            missing chargeType    | {"amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"}                           | chargeType
            unknown chargeType    | {"chargeType": "YEARLY", "amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"}  | chargeType
            missing amount        | {"chargeType": "MONTHLY", "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"}              | amount
            negative amount       | {"chargeType": "MONTHLY", "amount": -0.01, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"} | amount
            three decimals        | {"chargeType": "MONTHLY", "amount": 1.005, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"} | amount
            amount too large      | {"chargeType": "MONTHLY", "amount": 12345678901, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z"} | amount
            lower-case currency   | {"chargeType": "MONTHLY", "amount": 1, "currency": "inr", "validFrom": "2027-01-01T00:00:00Z"} | currency
            missing currency      | {"chargeType": "MONTHLY", "amount": 1, "validFrom": "2027-01-01T00:00:00Z"}                    | currency
            zero installments     | {"chargeType": "MONTHLY", "amount": 1, "currency": "INR", "installments": 0, "validFrom": "2027-01-01T00:00:00Z"} | installments
            validFrom no offset   | {"chargeType": "MONTHLY", "amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00"} | validFrom
            validTo not a date    | {"chargeType": "MONTHLY", "amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z", "validTo": "soon"} | validTo
            validFrom nanoseconds | {"chargeType": "MONTHLY", "amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00.0000004Z"} | validFrom
            validTo nanoseconds   | {"chargeType": "MONTHLY", "amount": 1, "currency": "INR", "validFrom": "2027-01-01T00:00:00Z", "validTo": "2027-01-02T00:00:00.000000400Z"} | validTo
            """)
    void invalidPriceIsRejectedWith400NamingTheField(String description, String body, String field)
            throws Exception {
        postJson("/admin/products/PO_12_IPHONE_17/prices", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value(field));

        verifyNoInteractions(service);
    }

    @Test
    void unknownProductFromTheServiceIsReturnedAs404() throws Exception {
        when(service.addPrice(eq("PO_MISSING"), any())).thenThrow(AdminApiException.notFound(
                "Product PO_MISSING does not exist", new Violation("UNKNOWN_PRODUCT", null, "no product")));

        postJson("/admin/products/PO_MISSING/prices", VALID_PRICE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_PRODUCT"))
                .andExpect(jsonPath("$.violations[0].field").doesNotExist());
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
