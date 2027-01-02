package com.catalog_service.demo.catalog.release.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FormulaError;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.model.SubscriptionType;
import com.catalog_service.demo.catalog.model.UsageUnit;

/** Reading a release workbook into rows (docs/catalog-redesign.md, section 15), and its 400 errors. */
class WorkbookReaderTest {

    private static final String PKG = "PKG_IPHONE_17_BLUE";
    private static final String SPEC = "SPEC_IPHONE_17_BLUE";
    private static final String SPEC_BUNDLE = "BND_IPHONE_17_BLUE_SPEC";
    private static final String PAYMENT_BUNDLE = "BND_PAYMENT_OPTIONS";
    private static final String INSURANCE_BUNDLE = "BND_DEVICE_INSURANCE";

    /**
     * The iPhone example of section 4 as a workbook: a one-time charge, RECURRING monthly charges of
     * 12, 24 and 36 payments and one with no fixed end, and a sale on the 12-month charge.
     */
    private static TestWorkbook iphone() {
        return TestWorkbook.withAllSheets()
                .row("Offering", PKG, "PACKAGE", "DEFAULT", "iPhone 17 Blue", 3, "Y", "DEVICE")
                .row("Bundle Offering", PKG, SPEC_BUNDLE, "BUNDLE", "SPECIFICATION", "iPhone 17 Blue", 1, 1, 1)
                .row("Bundle Offering", PKG, PAYMENT_BUNDLE, "BUNDLE", "PAYMENT", "Payment options", 1, 1, 2)
                .row("Bundle Offering", PKG, INSURANCE_BUNDLE, "BUNDLE", "SERVICE", "Device insurance", 0, 1, 3)
                .row("Product Offering", SPEC_BUNDLE, SPEC, "PRODUCT", "SPECIFICATION", "iPhone 17 Blue", "MANDATORY", 1)
                .row("Product Offering", PAYMENT_BUNDLE, "PO_OTC_IPHONE_17", "PRODUCT", "PAYMENT", "Pay once", null, 1)
                .row("Product Offering", PAYMENT_BUNDLE, "PO_12_IPHONE_17", "PRODUCT", "PAYMENT", "12 monthly payments",
                        "DEFAULT", 2)
                .row("Product Offering", PAYMENT_BUNDLE, "PO_24_IPHONE_17", "PRODUCT", "PAYMENT", "24 monthly payments",
                        "OPTIONAL", 3)
                .row("Product Offering", PAYMENT_BUNDLE, "PO_36_IPHONE_17", "PRODUCT", "PAYMENT", "36 monthly payments",
                        null, 4)
                .row("Product Offering", INSURANCE_BUNDLE, "PO_INS_MONTHLY_IP17", "PRODUCT", "PAYMENT",
                        "Device insurance", null, 1)
                .row("Product Attributes", SPEC, "RAM", "8 GB")
                .row("Product Attributes", SPEC, "Storage", "256 GB")
                .row("Product Attributes", SPEC, "imageUrl", "https://cdn.example/iphone17-blue.png")
                .row("Pricing", "CHG_OTC_IPHONE_17", "ONE_TIME", null, null, null, null, 79900, "INR")
                .row("Pricing", "CHG_12_IPHONE_17", "RECURRING", "MONTH", 1, 12, null, 7000, "INR")
                .row("Pricing", "CHG_12_IPHONE_17", "RECURRING", "MONTH", 1, 12, null, 6300, "INR",
                        "2027-01-15T10:00:00+05:30", "2027-01-20T00:00:00Z")
                .row("Pricing", "CHG_24_IPHONE_17", "RECURRING", "MONTH", 1, 24, null, 3700, "INR")
                .row("Pricing", "CHG_36_IPHONE_17", "RECURRING", "MONTH", 1, 36, null, 2600, "INR")
                .row("Pricing", "CHG_INS_MONTHLY", "RECURRING", "MONTH", 1, null, null, 299, "INR")
                .row("Product Offering Price", "PO_OTC_IPHONE_17", "CHG_OTC_IPHONE_17")
                .row("Product Offering Price", "PO_12_IPHONE_17", "CHG_12_IPHONE_17")
                .row("Product Offering Price", "PO_24_IPHONE_17", "CHG_24_IPHONE_17")
                .row("Product Offering Price", "PO_36_IPHONE_17", "CHG_36_IPHONE_17")
                .row("Product Offering Price", "PO_INS_MONTHLY_IP17", "CHG_INS_MONTHLY");
    }

    @Test
    void theIphoneExampleReadsIntoTypedRowsWithTheirExcelRowNumbers() {
        WorkbookRows rows = WorkbookReader.read(iphone().bytes());

        assertThat(rows.offerings()).containsExactly(
                new OfferingRow(2, PKG, "iPhone 17 Blue", 3, true, SubscriptionType.DEVICE));
        assertThat(rows.bundleOfferings()).containsExactly(
                new BundleOfferingRow(2, PKG, SPEC_BUNDLE, BundleType.SPECIFICATION, "iPhone 17 Blue", 1, 1, 1),
                new BundleOfferingRow(3, PKG, PAYMENT_BUNDLE, BundleType.PAYMENT, "Payment options", 1, 1, 2),
                new BundleOfferingRow(4, PKG, INSURANCE_BUNDLE, BundleType.SERVICE, "Device insurance", 0, 1, 3));
        assertThat(rows.productOfferings()).containsExactly(
                new ProductOfferingRow(2, SPEC_BUNDLE, SPEC, CatalogProductType.SPECIFICATION, "iPhone 17 Blue",
                        ProductSelection.MANDATORY, 1),
                new ProductOfferingRow(3, PAYMENT_BUNDLE, "PO_OTC_IPHONE_17", CatalogProductType.PAYMENT, "Pay once",
                        ProductSelection.OPTIONAL, 1),
                new ProductOfferingRow(4, PAYMENT_BUNDLE, "PO_12_IPHONE_17", CatalogProductType.PAYMENT,
                        "12 monthly payments", ProductSelection.DEFAULT, 2),
                new ProductOfferingRow(5, PAYMENT_BUNDLE, "PO_24_IPHONE_17", CatalogProductType.PAYMENT,
                        "24 monthly payments", ProductSelection.OPTIONAL, 3),
                new ProductOfferingRow(6, PAYMENT_BUNDLE, "PO_36_IPHONE_17", CatalogProductType.PAYMENT,
                        "36 monthly payments", ProductSelection.OPTIONAL, 4),
                new ProductOfferingRow(7, INSURANCE_BUNDLE, "PO_INS_MONTHLY_IP17", CatalogProductType.PAYMENT,
                        "Device insurance", ProductSelection.OPTIONAL, 1));
        assertThat(rows.productAttributes()).containsExactly(
                new ProductAttributeRow(2, SPEC, "RAM", "8 GB"),
                new ProductAttributeRow(3, SPEC, "Storage", "256 GB"),
                new ProductAttributeRow(4, SPEC, "imageUrl", "https://cdn.example/iphone17-blue.png"));
        assertThat(rows.pricing()).containsExactly(
                new PricingRow(2, "CHG_OTC_IPHONE_17", ChargeType.ONE_TIME, null, null, null, null,
                        new BigDecimal("79900.00"), "INR", null, null),
                new PricingRow(3, "CHG_12_IPHONE_17", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 12, null,
                        new BigDecimal("7000.00"), "INR", null, null),
                new PricingRow(4, "CHG_12_IPHONE_17", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 12, null,
                        new BigDecimal("6300.00"), "INR", Instant.parse("2027-01-15T04:30:00Z"),
                        Instant.parse("2027-01-20T00:00:00Z")),
                new PricingRow(5, "CHG_24_IPHONE_17", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 24, null,
                        new BigDecimal("3700.00"), "INR", null, null),
                new PricingRow(6, "CHG_36_IPHONE_17", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 36, null,
                        new BigDecimal("2600.00"), "INR", null, null),
                new PricingRow(7, "CHG_INS_MONTHLY", ChargeType.RECURRING, ChargePeriod.MONTH, 1, null, null,
                        new BigDecimal("299.00"), "INR", null, null));
        assertThat(rows.productOfferingPrices()).containsExactly(
                new ProductOfferingPriceRow(2, "PO_OTC_IPHONE_17", "CHG_OTC_IPHONE_17"),
                new ProductOfferingPriceRow(3, "PO_12_IPHONE_17", "CHG_12_IPHONE_17"),
                new ProductOfferingPriceRow(4, "PO_24_IPHONE_17", "CHG_24_IPHONE_17"),
                new ProductOfferingPriceRow(5, "PO_36_IPHONE_17", "CHG_36_IPHONE_17"),
                new ProductOfferingPriceRow(6, "PO_INS_MONTHLY_IP17", "CHG_INS_MONTHLY"));
    }

    @Test
    void theTemplateReadsBackAsSixEmptyListsWithoutErrors() {
        WorkbookRows rows = WorkbookReader.read(WorkbookTemplate.build());

        assertThat(rows).isEqualTo(new WorkbookRows(List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void theReadmeSheetIsNotRead() {
        TestWorkbook workbook = iphone().sheet("README", List.of("Anything", "goes"));
        workbook.row("README", 42, "2027-01-01", null, "more notes");

        assertThat(WorkbookReader.read(workbook.bytes())).isEqualTo(WorkbookReader.read(iphone().bytes()));
    }

    @Test
    void aWorkbookWithoutAReadmeSheetIsRead() {
        assertThat(WorkbookReader.read(iphone().bytes()).offerings()).hasSize(1);
    }

    @Test
    void inSalesNReadsAsNotInSales() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!F2").setCellValue("N");

        assertThat(WorkbookReader.read(workbook.bytes()).offerings())
                .containsExactly(new OfferingRow(2, PKG, "iPhone 17 Blue", 3, false, SubscriptionType.DEVICE));
    }

    @Test
    void anEmptySelectionReadsAsOptional() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("Product Offering", "BND_A", "PO_A", "PRODUCT", "SERVICE", "A", null, 1)
                .row("Product Offering", "BND_A", "PO_B", "PRODUCT", "SERVICE", "B", "   ", 2);

        assertThat(WorkbookReader.read(workbook.bytes()).productOfferings()).extracting(ProductOfferingRow::selection)
                .containsExactly(ProductSelection.OPTIONAL, ProductSelection.OPTIONAL);
    }

    @Test
    void anEmptyMaxSelectMeansNoUpperLimit() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("Bundle Offering", "PKG_A", "BND_A", "BUNDLE", "SERVICE", "A", 0, null, 1)
                .row("Bundle Offering", "PKG_A", "BND_B", "BUNDLE", "SERVICE", "B", 0, " ", 2);

        assertThat(WorkbookReader.read(workbook.bytes()).bundleOfferings()).containsExactly(
                new BundleOfferingRow(2, "PKG_A", "BND_A", BundleType.SERVICE, "A", 0, null, 1),
                new BundleOfferingRow(3, "PKG_A", "BND_B", BundleType.SERVICE, "B", 0, null, 2));
    }

    /** Whether these fit the charge type is checked later, as INVALID_CHARGE_TERMS. */
    @Test
    void theOptionalPricingCellsReadAsAbsentWhenEmpty() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("Pricing", "CHG_DATA", "USAGE", "", " ", null, "GB", 10.5, "INR", "  ", null)
                .row("Pricing", "CHG_ODD", "ONE_TIME", "DAY", 28, 3, "SMS", 1, "INR");

        assertThat(WorkbookReader.read(workbook.bytes()).pricing()).containsExactly(
                new PricingRow(2, "CHG_DATA", ChargeType.USAGE, null, null, null, UsageUnit.GB,
                        new BigDecimal("10.50"), "INR", null, null),
                new PricingRow(3, "CHG_ODD", ChargeType.ONE_TIME, ChargePeriod.DAY, 28, 3, UsageUnit.SMS,
                        new BigDecimal("1.00"), "INR", null, null));
    }

    @Test
    void surroundingWhitespaceOfTextIsStripped() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("Offering", "  " + PKG + " ", " PACKAGE", "DEFAULT ", " iPhone 17 Blue\t", 2, " Y ", "DEVICE ");

        assertThat(WorkbookReader.read(workbook.bytes()).offerings())
                .containsExactly(new OfferingRow(2, PKG, "iPhone 17 Blue", 2, true, SubscriptionType.DEVICE));
    }

    @Test
    void aBlankRowInTheMiddleOfASheetIsSkipped() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("Product Offering Price", "PO_A", "CHG_A")
                .row("Product Offering Price", "", "  ")
                .row("Product Offering Price")
                .row("Product Offering Price", "PO_B", "CHG_B");

        assertThat(WorkbookReader.read(workbook.bytes()).productOfferingPrices()).containsExactly(
                new ProductOfferingPriceRow(2, "PO_A", "CHG_A"), new ProductOfferingPriceRow(5, "PO_B", "CHG_B"));
    }

    @Test
    void aTypedAmountReadsAsTheDecimalTheAdminTyped() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!G3").setCellValue(4999.99);
        workbook.cell("Pricing!G5").setCellValue(0.1);
        workbook.cell("Pricing!G6").setCellValue(0.3);

        List<PricingRow> pricing = WorkbookReader.read(workbook.bytes()).pricing();

        assertThat(pricing.get(1).amount()).isEqualTo(new BigDecimal("4999.99"));
        assertThat(pricing.get(3).amount()).isEqualTo(new BigDecimal("0.10"))
                .isNotEqualByComparingTo(new BigDecimal(0.1));
        assertThat(pricing.get(4).amount()).isEqualTo(new BigDecimal("0.30"));
    }

    @Test
    void aNumberTypedAsTextInANumberColumnIsNotANumberCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!E2").setCellValue("3");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_NUMBER_CELL", "Offering!E2",
                "Excel stored this cell as text; enter a number"));
    }

    @Test
    void aDateCellInANumberColumnIsNotANumberCell() {
        TestWorkbook workbook = iphone();
        CellStyle dateStyle = workbook.workbook().createCellStyle();
        dateStyle.setDataFormat(workbook.workbook().createDataFormat().getFormat("yyyy-mm-dd"));
        workbook.cell("Pricing!D3").setCellValue(LocalDateTime.parse("1900-01-01T00:00:00"));
        workbook.cell("Pricing!D3").setCellStyle(dateStyle);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_NUMBER_CELL", "Pricing!D3",
                "Excel stored this cell as a date; enter a number"));
    }

    @Test
    void aFormulaInANumberColumnIsNotANumberCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Bundle Offering'!H3").setCellFormula("1+1");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_NUMBER_CELL", "'Bundle Offering'!H3",
                "Excel stored this cell as a formula; enter a number"));
    }

    @Test
    void aBooleanOrErrorCellInANumberColumnIsNotANumberCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!E3").setCellValue(true);
        workbook.cell("Pricing!G4").setCellErrorValue(FormulaError.DIV0.getCode());

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("NOT_NUMBER_CELL", "Pricing!E3", "Excel stored this cell as a boolean; enter a number"),
                new Violation("NOT_NUMBER_CELL", "Pricing!G4", "Excel stored this cell as an error value; enter a number"));
    }

    @Test
    void aNumericProductIdIsNotATextCellAndAskedToBeReenteredAsText() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Offering'!B3").setCellValue(12345);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_TEXT_CELL", "'Product Offering'!B3",
                "Excel stored this cell as a number; re-enter it as text"));
    }

    @Test
    void aDateCellInATextColumnIsNotATextCell() {
        TestWorkbook workbook = iphone();
        CellStyle dateStyle = workbook.workbook().createCellStyle();
        dateStyle.setDataFormat(workbook.workbook().createDataFormat().getFormat("yyyy-mm-dd"));
        workbook.cell("Pricing!I4").setCellValue(LocalDateTime.parse("2027-01-15T10:00:00"));
        workbook.cell("Pricing!I4").setCellStyle(dateStyle);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_TEXT_CELL", "Pricing!I4",
                "Excel stored this cell as a date; re-enter it as text"));
    }

    @Test
    void aBooleanOrFormulaCellInATextColumnIsNotATextCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!F2").setCellValue(true);
        workbook.cell("'Product Attributes'!C3").setCellFormula("\"256\"&\" GB\"");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("NOT_TEXT_CELL", "Offering!F2", "Excel stored this cell as a boolean; re-enter it as text"),
                new Violation("NOT_TEXT_CELL", "'Product Attributes'!C3",
                        "Excel stored this cell as a formula; re-enter it as text"));
    }

    @Test
    void aDecimalInAWholeNumberColumnIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Offering'!G4").setCellValue(1.5);

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "'Product Offering'!G4", "\"1.5\" must be a whole number"));
    }

    @Test
    void aWholeNumberBeyondTheIntRangeIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Bundle Offering'!H2").setCellValue(3_000_000_000d);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "'Bundle Offering'!H2",
                "\"3000000000\" must be a whole number from -2147483648 to 2147483647"));
    }

    /** Section 5: version >= 1, min_select >= 0, max_select >= 0, period_length > 0, payment_count > 0. */
    @Test
    void aWholeNumberBelowItsColumnsMinimumIsInvalid() {
        TestWorkbook lowest = iphone();
        lowest.cell("Offering!E2").setCellValue(1);
        lowest.cell("'Bundle Offering'!F2").setCellValue(0);
        lowest.cell("'Bundle Offering'!G2").setCellValue(0);
        lowest.cell("'Bundle Offering'!H2").setCellValue(-1);
        lowest.cell("Pricing!D3").setCellValue(1);
        lowest.cell("Pricing!E3").setCellValue(1);

        WorkbookRows rows = WorkbookReader.read(lowest.bytes());
        assertThat(rows.offerings().get(0).version()).isEqualTo(1);
        assertThat(rows.bundleOfferings().get(0)).extracting(BundleOfferingRow::minSelect, BundleOfferingRow::maxSelect,
                BundleOfferingRow::sortOrder).containsExactly(0, 0, -1);
        assertThat(rows.pricing().get(1)).extracting(PricingRow::periodLength, PricingRow::paymentCount)
                .containsExactly(1, 1);

        TestWorkbook belowLowest = iphone();
        belowLowest.cell("Offering!E2").setCellValue(0);
        belowLowest.cell("'Bundle Offering'!F2").setCellValue(-1);
        belowLowest.cell("'Bundle Offering'!G2").setCellValue(-1);
        belowLowest.cell("Pricing!D3").setCellValue(0);
        belowLowest.cell("Pricing!E3").setCellValue(0);

        assertThat(errors(belowLowest.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Offering!E2", "\"0\" must be a whole number from 1 to 2147483647"),
                new Violation("INVALID_VALUE", "'Bundle Offering'!F2",
                        "\"-1\" must be a whole number from 0 to 2147483647"),
                new Violation("INVALID_VALUE", "'Bundle Offering'!G2",
                        "\"-1\" must be a whole number from 0 to 2147483647"),
                new Violation("INVALID_VALUE", "Pricing!D3", "\"0\" must be a whole number from 1 to 2147483647"),
                new Violation("INVALID_VALUE", "Pricing!E3", "\"0\" must be a whole number from 1 to 2147483647"));
    }

    @Test
    void anAmountWithThreeDecimalsIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!G3").setCellValue(7000.005);

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Pricing!G3", "\"7000.005\" must have at most 2 decimals"));
    }

    @Test
    void aNegativeAmountIsInvalidAndZeroIsAllowed() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!G2").setCellValue(0);
        assertThat(WorkbookReader.read(workbook.bytes()).pricing().get(0).amount()).isEqualTo(new BigDecimal("0.00"));

        workbook.cell("Pricing!G3").setCellValue(-0.01);

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Pricing!G3", "\"-0.01\" must be at least 0"));
    }

    /** numeric(12,2): at most 10 digits before the decimal point. */
    @Test
    void anAmountWithMoreThanTenDigitsBeforeThePointIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!G2").setCellValue(9_999_999_999.99);
        assertThat(WorkbookReader.read(workbook.bytes()).pricing().get(0).amount())
                .isEqualTo(new BigDecimal("9999999999.99"));

        workbook.cell("Pricing!G3").setCellValue(10_000_000_000d);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "Pricing!G3",
                "\"10000000000\" must have at most 10 digits before the decimal point"));
    }

    /** The varchar sizes of V4__catalog_packages.sql: IDs 64, names 255, attribute names 100 and values 1000. */
    @Test
    void textLongerThanItsColumnIsInvalid() {
        List<Map.Entry<String, Integer>> sizes = List.of(
                Map.entry("Offering!A2", 64), Map.entry("Offering!D2", 255),
                Map.entry("'Bundle Offering'!A2", 64), Map.entry("'Bundle Offering'!B2", 64),
                Map.entry("'Bundle Offering'!E2", 255),
                Map.entry("'Product Offering'!A2", 64), Map.entry("'Product Offering'!B2", 64),
                Map.entry("'Product Offering'!E2", 255),
                Map.entry("'Product Attributes'!A2", 64), Map.entry("'Product Attributes'!B2", 100),
                Map.entry("'Product Attributes'!C2", 1000),
                Map.entry("Pricing!A2", 64),
                Map.entry("'Product Offering Price'!A2", 64), Map.entry("'Product Offering Price'!B2", 64));
        TestWorkbook longest = iphone();
        sizes.forEach(size -> longest.cell(size.getKey()).setCellValue("x".repeat(size.getValue())));

        WorkbookRows rows = WorkbookReader.read(longest.bytes());
        assertThat(rows.offerings().get(0).packageId()).hasSize(64);
        assertThat(rows.productAttributes().get(0)).extracting(ProductAttributeRow::attributeName,
                ProductAttributeRow::attributeValue).containsExactly("x".repeat(100), "x".repeat(1000));

        TestWorkbook tooLong = iphone();
        sizes.forEach(size -> tooLong.cell(size.getKey()).setCellValue("x".repeat(size.getValue() + 1)));

        assertThat(errors(tooLong.bytes())).containsExactlyElementsOf(sizes.stream()
                .map(size -> new Violation("INVALID_VALUE", size.getKey(),
                        "must be at most " + size.getValue() + " characters, not " + (size.getValue() + 1)))
                .toList());
    }

    /** varchar(n) counts characters, so a supplementary character such as an emoji counts once, not twice. */
    @Test
    void textLengthCountsCharactersNotUtf16Units() {
        String emoji = "\uD83D\uDCF1";
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!D2").setCellValue(emoji.repeat(255));
        assertThat(WorkbookReader.read(workbook.bytes()).offerings().get(0).name()).isEqualTo(emoji.repeat(255));

        workbook.cell("Offering!D2").setCellValue(emoji.repeat(256));

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Offering!D2", "must be at most 255 characters, not 256"));
    }

    @Test
    void aCurrencyThatIsNotThreeUpperCaseLettersIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!H2").setCellValue("EUR");
        assertThat(WorkbookReader.read(workbook.bytes()).pricing().get(0).currency()).isEqualTo("EUR");

        workbook.cell("Pricing!H3").setCellValue("inr");
        workbook.cell("Pricing!H4").setCellValue("INRS");
        workbook.cell("Pricing!H5").setCellValue("IN");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Pricing!H3", "\"inr\" must be a three-letter upper-case ISO 4217 code"),
                new Violation("INVALID_VALUE", "Pricing!H4", "\"INRS\" must be a three-letter upper-case ISO 4217 code"),
                new Violation("INVALID_VALUE", "Pricing!H5", "\"IN\" must be a three-letter upper-case ISO 4217 code"));
    }

    @Test
    void aTypeOtherThanTheSheetsTypeIsInvalidAndTheAllowedValueIsNamed() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!B2").setCellValue("BUNDLE");
        workbook.cell("'Bundle Offering'!C3").setCellValue("PRODUCT");
        workbook.cell("'Product Offering'!C2").setCellValue("product");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Offering!B2", "\"BUNDLE\" must be PACKAGE"),
                new Violation("INVALID_VALUE", "'Bundle Offering'!C3", "\"PRODUCT\" must be BUNDLE"),
                new Violation("INVALID_VALUE", "'Product Offering'!C2", "\"product\" must be PRODUCT"));
    }

    @Test
    void anOfferingSubtypeOtherThanDefaultIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!C2").setCellValue("SPECIFICATION");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Offering!C2", "\"SPECIFICATION\" must be DEFAULT"));
    }

    @Test
    void inSalesOtherThanYOrNIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!F2").setCellValue("yes");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("INVALID_VALUE", "Offering!F2", "\"yes\" must be one of [Y, N]"));
    }

    @Test
    void anUnknownEnumValueIsInvalidAndTheAllowedValuesAreNamed() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Offering'!D3").setCellValue("PHONE");
        workbook.cell("Pricing!B2").setCellValue("MONTHLY");
        workbook.cell("Pricing!C3").setCellValue("month");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "'Product Offering'!D3",
                        "\"PHONE\" must be one of [SPECIFICATION, PAYMENT, SERVICE]"),
                new Violation("INVALID_VALUE", "Pricing!B2", "\"MONTHLY\" must be one of [ONE_TIME, RECURRING, USAGE]"),
                new Violation("INVALID_VALUE", "Pricing!C3", "\"month\" must be one of [DAY, WEEK, MONTH, YEAR]"));
    }

    @Test
    void anUnknownSelectionOrSubscriptionTypeIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!G2").setCellValue("PHONE");
        workbook.cell("'Product Offering'!F4").setCellValue("optional");

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field).containsExactly(
                tuple("INVALID_VALUE", "Offering!G2"), tuple("INVALID_VALUE", "'Product Offering'!F4"));
    }

    @Test
    void aValidFromWithoutAnOffsetIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!I4").setCellValue("2027-01-15T10:00:00");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "Pricing!I4",
                "\"2027-01-15T10:00:00\" must be an ISO-8601 instant with an offset, for example 2027-01-15T10:00:00Z"));
    }

    @Test
    void aValidFromOrValidToWithAPartSmallerThanAMicrosecondIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!I4").setCellValue("2027-01-15T10:00:00.0000001+05:30");
        workbook.cell("Pricing!J4").setCellValue("2027-01-20T00:00:00.123456789Z");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("INVALID_VALUE", "Pricing!I4",
                        "\"2027-01-15T10:00:00.0000001+05:30\" must not have a part smaller than a microsecond"),
                new Violation("INVALID_VALUE", "Pricing!J4",
                        "\"2027-01-20T00:00:00.123456789Z\" must not have a part smaller than a microsecond"));
    }

    @Test
    void aMissingSortOrderIsReportedWithItsCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Offering'!G3").setBlank();
        workbook.cell("'Bundle Offering'!H2").setCellValue(" ");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("MISSING_VALUE", "'Bundle Offering'!H2", "sort_order is required"),
                new Violation("MISSING_VALUE", "'Product Offering'!G3", "sort_order is required"));
    }

    @Test
    void aMissingTypeOrTextCellIsReportedWithItsCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Bundle Offering'!C2").setBlank();
        workbook.cell("'Product Attributes'!C2").setCellValue("");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("MISSING_VALUE", "'Bundle Offering'!C2", "type is required"),
                new Violation("MISSING_VALUE", "'Product Attributes'!C2", "attribute_value is required"));
    }

    @Test
    void aCellIsNamedAsExcelWritesItWithTheSheetQuotedWhenItsNameHasASpace() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!E2").setCellValue(1.5);
        workbook.cell("'Bundle Offering'!F3").setCellValue(1.5);

        assertThat(errors(workbook.bytes())).extracting(Violation::field)
                .containsExactly("Offering!E2", "'Bundle Offering'!F3");
    }

    @Test
    void aMissingHeaderIsReportedAtItsHeaderCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!D1").setBlank();

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("BAD_HEADER", "Offering!D1", "the header name is missing"));
    }

    @Test
    void headersInTheWrongOrderAreReportedAtEachMisplacedHeader() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Attributes'!B1").setCellValue("attribute_value");
        workbook.cell("'Product Attributes'!C1").setCellValue("attribute_name");

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field).containsExactly(
                tuple("BAD_HEADER", "'Product Attributes'!B1"), tuple("BAD_HEADER", "'Product Attributes'!C1"));
    }

    @Test
    void aMisspelledHeaderIsReportedAndTheSheetsRowsAreNotRead() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Bundle Offering'!H1").setCellValue("sortorder");
        workbook.cell("'Bundle Offering'!H2").setCellValue("first");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("BAD_HEADER", "'Bundle Offering'!H1", "must be sort_order, not \"sortorder\""));
    }

    @Test
    void headersAreCaseSensitive() {
        TestWorkbook workbook = iphone();
        workbook.cell("Pricing!A1").setCellValue("Charge_ID");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("BAD_HEADER", "Pricing!A1", "must be charge_id, not \"Charge_ID\""));
    }

    @Test
    void aHeaderWithATrailingSpaceIsNotTheColumnName() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!D1").setCellValue("name ");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("BAD_HEADER", "Offering!D1", "must be name, not \"name \""));
    }

    @Test
    void aBlankCellRightOfTheLastHeaderIsNotAHeader() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Attributes'!D1").setCellValue("  ");

        assertThat(WorkbookReader.read(workbook.bytes())).isEqualTo(WorkbookReader.read(iphone().bytes()));
    }

    @Test
    void anExtraColumnIsReportedAtItsHeaderCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Product Attributes'!D1").setCellValue("unit");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("BAD_HEADER", "'Product Attributes'!D1", "\"unit\" is not a column of this sheet"));
    }

    @Test
    void aValueRightOfTheLastColumnIsReportedAtItsCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("'Bundle Offering'!I3").setCellValue("note");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("CELL_OUTSIDE_COLUMNS",
                "'Bundle Offering'!I3", "this sheet has no column here: its last column is H (sort_order)"));
    }

    @Test
    void aValueRightOfTheLastColumnOfAnOtherwiseEmptyRowIsReported() {
        TestWorkbook workbook = iphone();
        workbook.cell("Offering!J9").setCellValue(7);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("CELL_OUTSIDE_COLUMNS", "Offering!J9",
                "this sheet has no column here: its last column is G (subscription_type)"));
    }

    @Test
    void anUnknownSheetIsReportedByName() {
        TestWorkbook workbook = iphone().sheet("notes", List.of("anything"));

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("UNKNOWN_SHEET", "notes", "is not a sheet of the release workbook"));
    }

    @Test
    void aSheetNamedInADifferentCaseIsUnknownAndItsRowsAreNotRead() {
        TestWorkbook workbook = iphone().removeSheet("Bundle Offering")
                .sheet("Bundle offering", TestWorkbook.DOC_SHEETS.get("Bundle Offering"))
                .row("Bundle offering", PKG, SPEC_BUNDLE, "BUNDLE", "SPECIFICATION", "iPhone 17 Blue", "one", 1, 1);

        assertThat(errors(workbook.bytes())).containsExactlyInAnyOrder(
                new Violation("UNKNOWN_SHEET", "Bundle offering", "is not a sheet of the release workbook"),
                new Violation("MISSING_SHEET", "Bundle Offering", "the sheet is missing"));
    }

    @Test
    void aMissingSheetIsReportedByName() {
        TestWorkbook workbook = iphone().removeSheet("Product Offering Price");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("MISSING_SHEET", "Product Offering Price", "the sheet is missing"));
    }

    @Test
    void bytesThatAreNotAWorkbookAreRejectedAsNotXlsx() {
        assertThat(errors("package_id,type,subtype\n".getBytes())).extracting(Violation::rule, Violation::field)
                .containsExactly(tuple("NOT_XLSX", null));
        assertThat(errors(new byte[0])).extracting(Violation::rule).containsExactly("NOT_XLSX");
    }

    @Test
    void aLegacyXlsWorkbookIsRejectedAsNotXlsx() throws Exception {
        ByteArrayOutputStream xls = new ByteArrayOutputStream();
        try (HSSFWorkbook workbook = new HSSFWorkbook()) {
            workbook.createSheet("Offering");
            workbook.write(xls);
        }

        assertThat(errors(xls.toByteArray())).extracting(Violation::rule).containsExactly("NOT_XLSX");
    }

    @Test
    void aFileLargerThan5MbIsRejectedBeforeItIsOpened() {
        assertThat(errors(new byte[5 * 1024 * 1024 + 1])).extracting(Violation::rule, Violation::field)
                .containsExactly(tuple("FILE_TOO_LARGE", null));
    }

    @Test
    void aSheetWith10000RowsIsRead() {
        TestWorkbook workbook = TestWorkbook.withAllSheets();
        for (int i = 0; i < 10_000; i++) {
            workbook.row("Product Attributes", SPEC, "attribute " + i, "value");
        }

        assertThat(WorkbookReader.read(workbook.bytes()).productAttributes()).hasSize(10_000);
    }

    @Test
    void aSheetWithMoreThan10000RowsIsRejectedAsAWhole() {
        TestWorkbook workbook = TestWorkbook.withAllSheets();
        for (int i = 0; i < 10_001; i++) {
            workbook.row("Product Attributes", SPEC, "attribute " + i, "value");
        }

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("TOO_MANY_ROWS", "Product Attributes", "has more than 10000 rows"));
    }

    @Test
    void everyErrorInTheWorkbookIsReportedTogether() {
        TestWorkbook workbook = iphone().sheet("notes", List.of("anything")).removeSheet("Product Attributes");
        workbook.cell("Offering!E2").setCellValue("3");
        workbook.cell("Offering!F2").setCellValue("maybe");
        workbook.cell("'Bundle Offering'!C3").setCellValue("PRODUCT");
        workbook.cell("'Bundle Offering'!I4").setCellValue("note");
        workbook.cell("'Product Offering'!B3").setCellValue(123);
        workbook.cell("'Product Offering'!G4").setBlank();
        workbook.cell("Pricing!C1").setCellValue("periods");
        workbook.cell("Pricing!G3").setCellValue("not read under a bad header");
        workbook.cell("'Product Offering Price'!B2").setCellValue(true);

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field).containsExactly(
                tuple("UNKNOWN_SHEET", "notes"),
                tuple("NOT_NUMBER_CELL", "Offering!E2"),
                tuple("INVALID_VALUE", "Offering!F2"),
                tuple("CELL_OUTSIDE_COLUMNS", "'Bundle Offering'!I4"),
                tuple("INVALID_VALUE", "'Bundle Offering'!C3"),
                tuple("NOT_TEXT_CELL", "'Product Offering'!B3"),
                tuple("MISSING_VALUE", "'Product Offering'!G4"),
                tuple("MISSING_SHEET", "Product Attributes"),
                tuple("BAD_HEADER", "Pricing!C1"),
                tuple("NOT_TEXT_CELL", "'Product Offering Price'!B2"));
    }

    private static List<Violation> errors(byte[] xlsx) {
        try {
            WorkbookReader.read(xlsx);
        } catch (AdminApiException e) {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.toApiError().error()).isEqualTo("BAD_REQUEST");
            assertThat(e.toApiError().message()).isEqualTo("The workbook is malformed");
            return e.toApiError().violations();
        }
        return fail("expected the workbook to be rejected");
    }
}
