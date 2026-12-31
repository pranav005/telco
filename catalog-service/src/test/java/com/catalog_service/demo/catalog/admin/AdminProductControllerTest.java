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

import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.PriceKind;

/**
 * Request validation and status codes of the products admin API, with the service mocked. Every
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
    void createProductReturns201WithTheProductByBusinessId() throws Exception {
        when(service.createProduct(any())).thenReturn(new ProductResponse("SPEC_IPHONE_17_BLUE", "iPhone 17 Blue",
                CatalogProductType.SPECIFICATION, List.of(new AttributeEntry("RAM", "8 GB"))));

        postJson("/admin/products", """
                {"productId": "SPEC_IPHONE_17_BLUE", "name": "iPhone 17 Blue", "productType": "SPECIFICATION",
                 "attributes": [{"name": "RAM", "value": "8 GB"}]}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("SPEC_IPHONE_17_BLUE"))
                .andExpect(jsonPath("$.productType").value("SPECIFICATION"))
                .andExpect(jsonPath("$.attributes[0].name").value("RAM"))
                .andExpect(jsonPath("$.attributes[0].value").value("8 GB"))
                .andExpect(jsonPath("$.id").doesNotExist());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            blank productId     | {"productId": " ", "name": "n", "productType": "PAYMENT"}                    | productId
            productId too long  | {"productId": "PO_01234567890123456789012345678901234567890123456789012345678901", "name": "n", "productType": "PAYMENT"} | productId
            missing name        | {"productId": "PO_X", "productType": "PAYMENT"}                              | name
            missing type        | {"productId": "PO_X", "name": "n"}                                           | productType
            unknown type        | {"productId": "PO_X", "name": "n", "productType": "DEVICE"}                  | productType
            null attribute      | {"productId": "PO_X", "name": "n", "productType": "PAYMENT", "attributes": [null]} | attributes[0]
            blank attr name     | {"productId": "PO_X", "name": "n", "productType": "PAYMENT", "attributes": [{"name": "", "value": "v"}]} | attributes[0].name
            missing attr value  | {"productId": "PO_X", "name": "n", "productType": "PAYMENT", "attributes": [{"name": "RAM"}]} | attributes[0].value
            attributes as object | {"productId": "PO_X", "name": "n", "productType": "PAYMENT", "attributes": {"RAM": "8 GB"}} | attributes
            """)
    void invalidProductIsRejectedWith400NamingTheField(String description, String body, String field)
            throws Exception {
        postJson("/admin/products", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value(field));

        verifyNoInteractions(service);
    }

    @Test
    void unknownProductTypeNamesTheAllowedValues() throws Exception {
        postJson("/admin/products", """
                {"productId": "PO_X", "name": "n", "productType": "DEVICE"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].message").value("must be one of [SPECIFICATION, PAYMENT, SERVICE]"));
    }

    @Test
    void unknownFieldsOfAProductAreRejectedWith400ListingEachOneWithItsPath() throws Exception {
        postJson("/admin/products", """
                {"productId": "PO_X", "name": "n", "productType": "PAYMENT", "colour": "Blue",
                 "attributes": [{"name": "RAM", "value": "8 GB", "unit": "GB"}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[*].rule").value(containsInAnyOrder("UNKNOWN_FIELD", "UNKNOWN_FIELD")))
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder("colour", "attributes[0].unit")));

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
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("UNKNOWN_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value("kind"));

        verifyNoInteractions(service);
    }

    /** Unknown fields are reported only for a body that can be read; otherwise the read error is reported. */
    @Test
    void aProductThatCannotBeReadReportsTheReadErrorNotTheUnknownFieldsReadBeforeIt() throws Exception {
        postJson("/admin/products", """
                {"productId": "PO_X", "name": "n", "attributes": [{"name": "RAM", "value": "8 GB", "unit": "GB"}],
                 "productType": "HARDWARE", "colour": "Blue"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations", hasSize(1)))
                .andExpect(jsonPath("$.violations[0].rule").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.violations[0].field").value("productType"));

        verifyNoInteractions(service);
    }

    @Test
    void everyInvalidFieldIsListed() throws Exception {
        postJson("/admin/products", """
                {"productId": "", "attributes": [{"name": "", "value": ""}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[*].field").value(containsInAnyOrder(
                        "productId", "name", "productType", "attributes[0].name", "attributes[0].value")));
    }

    @Test
    void unreadableJsonIsRejectedWith400() throws Exception {
        postJson("/admin/products", "{\"productId\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.violations[0].rule").value("MALFORMED_JSON"));

        verifyNoInteractions(service);
    }

    @Test
    void conflictFromTheServiceIsReturnedAs409() throws Exception {
        when(service.createProduct(any())).thenThrow(AdminApiException.conflict("Product PO_X already exists",
                new Violation("DUPLICATE_PRODUCT_ID", "productId", "taken")));

        postJson("/admin/products", """
                {"productId": "PO_X", "name": "n", "productType": "PAYMENT"}
                """)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Product PO_X already exists"))
                .andExpect(jsonPath("$.violations[0].rule").value("DUPLICATE_PRODUCT_ID"))
                .andExpect(jsonPath("$.violations[0].field").value("productId"));
    }

    @Test
    void businessRuleViolationsFromTheServiceAreReturnedAs422WithEveryViolation() throws Exception {
        when(service.createProduct(any())).thenThrow(AdminApiException.unprocessable("breaks rules", List.of(
                new Violation("DUPLICATE_ATTRIBUTE", "attributes[1].name", "RAM repeated"),
                new Violation("DUPLICATE_ATTRIBUTE", "attributes[3].name", "Storage repeated"))));

        postJson("/admin/products", """
                {"productId": "PO_X", "name": "n", "productType": "PAYMENT"}
                """)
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
