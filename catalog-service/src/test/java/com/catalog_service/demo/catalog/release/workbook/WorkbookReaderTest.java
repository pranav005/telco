package com.catalog_service.demo.catalog.release.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellStyle;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductSelection;

/** Reading a release workbook into rows (docs/catalog-redesign.md, section 15), and its 400 errors. */
class WorkbookReaderTest {

    private static final String PKG = "PKG_IPHONE_17_BLUE";
    private static final String SPEC = "SPEC_IPHONE_17_BLUE";

    /** The iPhone example of section 4, with a sale on the 12-month plan. */
    private static TestWorkbook iphone() {
        return TestWorkbook.withAllSheets()
                .row("packages", PKG, "1", "iPhone 17 Blue")
                .row("products", SPEC, "iPhone 17 Blue", "SPECIFICATION")
                .row("products", "PO_OTC_IPHONE_17", "Pay once", "PAYMENT")
                .row("products", "PO_12_IPHONE_17", "12 monthly payments", "PAYMENT")
                .row("products", "PO_24_IPHONE_17", "24 monthly payments", "PAYMENT")
                .row("products", "PO_36_IPHONE_17", "36 monthly payments", "PAYMENT")
                .row("products", "PO_INS_MONTHLY_IP17", "Device insurance", "PAYMENT")
                .row("attributes", SPEC, "RAM", "8 GB")
                .row("attributes", SPEC, "Storage", "256 GB")
                .row("attributes", SPEC, "imageUrl", "https://cdn.example.com/iphone-17-blue.png")
                .row("prices", "PO_OTC_IPHONE_17", "ONE_TIME", "79900.00", "INR")
                .row("prices", "PO_12_IPHONE_17", "MONTHLY", "7000.00", "INR", "12")
                .row("prices", "PO_12_IPHONE_17", "MONTHLY", "6500.00", "INR", "12",
                        "2027-02-01T00:00:00+05:30", "2027-02-15T00:00:00Z")
                .row("prices", "PO_24_IPHONE_17", "MONTHLY", "3500.00", "INR", "24")
                .row("prices", "PO_36_IPHONE_17", "MONTHLY", "2400.00", "INR", "36")
                .row("prices", "PO_INS_MONTHLY_IP17", "MONTHLY", "499.00", "INR")
                .row("bundles", PKG, "BND_IPHONE_17_BLUE_SPEC", "", "iPhone 17 Blue", "SPECIFICATION", "true", "1", "1", "1")
                .row("bundles", PKG, "BND_PAYMENT_OPTIONS", "", "Payment options", "PAYMENT", "true", "1", "1", "2")
                .row("bundles", PKG, "BND_DEVICE_INSURANCE", "", "Device insurance", "SERVICE", "false", "1", "1", "3")
                .row("bundle_items", PKG, "BND_IPHONE_17_BLUE_SPEC", SPEC, "1", "MANDATORY")
                .row("bundle_items", PKG, "BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", "1", "")
                .row("bundle_items", PKG, "BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", "2", "DEFAULT")
                .row("bundle_items", PKG, "BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", "3", "")
                .row("bundle_items", PKG, "BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", "4", "")
                .row("bundle_items", PKG, "BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", "1", "");
    }

    @Test
    void theIphoneExampleReadsIntoTypedRowsWithTheirExcelRowNumbers() {
        WorkbookRows rows = WorkbookReader.read(iphone().bytes());

        assertThat(rows.packages()).containsExactly(new PackageRow(2, PKG, 1, "iPhone 17 Blue"));
        assertThat(rows.products()).containsExactly(
                new ProductRow(2, SPEC, "iPhone 17 Blue", CatalogProductType.SPECIFICATION),
                new ProductRow(3, "PO_OTC_IPHONE_17", "Pay once", CatalogProductType.PAYMENT),
                new ProductRow(4, "PO_12_IPHONE_17", "12 monthly payments", CatalogProductType.PAYMENT),
                new ProductRow(5, "PO_24_IPHONE_17", "24 monthly payments", CatalogProductType.PAYMENT),
                new ProductRow(6, "PO_36_IPHONE_17", "36 monthly payments", CatalogProductType.PAYMENT),
                new ProductRow(7, "PO_INS_MONTHLY_IP17", "Device insurance", CatalogProductType.PAYMENT));
        assertThat(rows.attributes()).containsExactly(
                new AttributeRow(2, SPEC, "RAM", "8 GB"),
                new AttributeRow(3, SPEC, "Storage", "256 GB"),
                new AttributeRow(4, SPEC, "imageUrl", "https://cdn.example.com/iphone-17-blue.png"));
        assertThat(rows.prices()).containsExactly(
                new PriceRow(2, "PO_OTC_IPHONE_17", ChargeType.ONE_TIME, new BigDecimal("79900.00"), "INR", null, null, null),
                new PriceRow(3, "PO_12_IPHONE_17", ChargeType.MONTHLY, new BigDecimal("7000.00"), "INR", 12, null, null),
                new PriceRow(4, "PO_12_IPHONE_17", ChargeType.MONTHLY, new BigDecimal("6500.00"), "INR", 12,
                        Instant.parse("2027-01-31T18:30:00Z"), Instant.parse("2027-02-15T00:00:00Z")),
                new PriceRow(5, "PO_24_IPHONE_17", ChargeType.MONTHLY, new BigDecimal("3500.00"), "INR", 24, null, null),
                new PriceRow(6, "PO_36_IPHONE_17", ChargeType.MONTHLY, new BigDecimal("2400.00"), "INR", 36, null, null),
                new PriceRow(7, "PO_INS_MONTHLY_IP17", ChargeType.MONTHLY, new BigDecimal("499.00"), "INR", null, null, null));
        assertThat(rows.bundles()).containsExactly(
                new BundleRow(2, PKG, "BND_IPHONE_17_BLUE_SPEC", null, "iPhone 17 Blue", BundleType.SPECIFICATION, true, 1, 1, 1),
                new BundleRow(3, PKG, "BND_PAYMENT_OPTIONS", null, "Payment options", BundleType.PAYMENT, true, 1, 1, 2),
                new BundleRow(4, PKG, "BND_DEVICE_INSURANCE", null, "Device insurance", BundleType.SERVICE, false, 1, 1, 3));
        assertThat(rows.bundleItems()).containsExactly(
                new BundleItemRow(2, PKG, "BND_IPHONE_17_BLUE_SPEC", SPEC, 1, ProductSelection.MANDATORY),
                new BundleItemRow(3, PKG, "BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", 1, ProductSelection.OPTIONAL),
                new BundleItemRow(4, PKG, "BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 2, ProductSelection.DEFAULT),
                new BundleItemRow(5, PKG, "BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", 3, ProductSelection.OPTIONAL),
                new BundleItemRow(6, PKG, "BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", 4, ProductSelection.OPTIONAL),
                new BundleItemRow(7, PKG, "BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", 1, ProductSelection.OPTIONAL));
    }

    @Test
    void theTemplateReadsBackAsSixEmptyListsIgnoringTheInstructionsSheet() {
        WorkbookRows rows = WorkbookReader.read(WorkbookTemplate.build());

        assertThat(rows).isEqualTo(new WorkbookRows(List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void emptyOptionalCellsReadAsAbsentAndAnEmptySelectionAsOptional() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("prices", "PO_INS", "MONTHLY", "499.00", "INR", "", " ", null)
                .row("bundles", PKG, "BND_CHILD", "  ", "Child", "SERVICE", "false", "0", "", "1")
                .row("bundle_items", PKG, "BND_CHILD", "PO_INS", "1", "   ");

        WorkbookRows rows = WorkbookReader.read(workbook.bytes());

        assertThat(rows.prices()).containsExactly(
                new PriceRow(2, "PO_INS", ChargeType.MONTHLY, new BigDecimal("499.00"), "INR", null, null, null));
        assertThat(rows.bundles()).containsExactly(
                new BundleRow(2, PKG, "BND_CHILD", null, "Child", BundleType.SERVICE, false, 0, null, 1));
        assertThat(rows.bundleItems()).containsExactly(
                new BundleItemRow(2, PKG, "BND_CHILD", "PO_INS", 1, ProductSelection.OPTIONAL));
    }

    @Test
    void surroundingWhitespaceIsTrimmed() {
        TestWorkbook workbook = TestWorkbook.withAllSheets().row("packages", "  " + PKG + " ", " 2 ", " iPhone 17 Blue\t");

        assertThat(WorkbookReader.read(workbook.bytes()).packages())
                .containsExactly(new PackageRow(2, PKG, 2, "iPhone 17 Blue"));
    }

    @Test
    void aBlankRowInTheMiddleOfASheetIsSkipped() {
        TestWorkbook workbook = TestWorkbook.withAllSheets()
                .row("packages", "PKG_A", "1", "A")
                .row("packages", "", "  ", null)
                .row("packages")
                .row("packages", "PKG_B", "1", "B");

        assertThat(WorkbookReader.read(workbook.bytes()).packages())
                .containsExactly(new PackageRow(2, "PKG_A", 1, "A"), new PackageRow(5, "PKG_B", 1, "B"));
    }

    @Test
    void aNumberCellIsRejectedWithItsCellAndAskedToBeReenteredAsText() {
        TestWorkbook workbook = iphone();
        workbook.cell("prices!C2").setCellValue(79900);

        List<Violation> errors = errors(workbook.bytes());

        assertThat(errors).containsExactly(new Violation("NOT_TEXT_CELL", "prices!C2",
                "Excel stored this cell as a number; re-enter it as text"));
    }

    @Test
    void aDateCellIsRejectedAsNotText() {
        TestWorkbook workbook = iphone();
        CellStyle dateStyle = workbook.workbook().createCellStyle();
        dateStyle.setDataFormat(workbook.workbook().createDataFormat().getFormat("yyyy-mm-dd"));
        workbook.cell("prices!F4").setCellValue(LocalDateTime.parse("2027-02-01T00:00:00"));
        workbook.cell("prices!F4").setCellStyle(dateStyle);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_TEXT_CELL", "prices!F4",
                "Excel stored this cell as a date; re-enter it as text"));
    }

    @Test
    void aBooleanCellIsRejectedAsNotText() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundles!F3").setCellValue(true);

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_TEXT_CELL", "bundles!F3",
                "Excel stored this cell as a boolean; re-enter it as text"));
    }

    @Test
    void aFormulaCellIsRejectedAsNotText() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundles!G4").setCellFormula("0+1");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("NOT_TEXT_CELL", "bundles!G4",
                "Excel stored this cell as a formula; re-enter it as text"));
    }

    @Test
    void aValidFromWithoutAnOffsetIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("prices!F4").setCellValue("2027-02-01T00:00:00");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "prices!F4",
                "\"2027-02-01T00:00:00\" must be an ISO-8601 instant with an offset, for example 2027-01-15T10:00:00Z"));
    }

    @Test
    void requiredMustBeTrueOrFalse() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundles!F2").setCellValue("yes");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("INVALID_VALUE", "bundles!F2", "\"yes\" must be true or false"));
    }

    @Test
    void anUnknownProductTypeIsInvalidAndTheAllowedValuesAreNamed() {
        TestWorkbook workbook = iphone();
        workbook.cell("products!C3").setCellValue("PHONE");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "products!C3",
                "\"PHONE\" must be one of [SPECIFICATION, PAYMENT, SERVICE]"));
    }

    @Test
    void anUnknownSelectionIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundle_items!E3").setCellValue("optional");

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field)
                .containsExactly(tuple("INVALID_VALUE", "bundle_items!E3"));
    }

    @Test
    void anAmountWithMoreThanTwoDecimalsIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("prices!C3").setCellValue("7000.005");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("INVALID_VALUE", "prices!C3",
                "\"7000.005\" must be a decimal number with at most 2 decimals"));
    }

    @Test
    void aVersionThatIsNotAWholeNumberIsInvalid() {
        TestWorkbook workbook = iphone();
        workbook.cell("packages!B2").setCellValue("1.5");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("INVALID_VALUE", "packages!B2", "\"1.5\" must be a whole number"));
    }

    @Test
    void aMissingRequiredCellIsReportedWithItsCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("products!B3").setBlank();

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("MISSING_VALUE", "products!B3", "name is required"));
    }

    @Test
    void aMissingHeaderIsReportedAtItsHeaderCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("packages!C1").setBlank();

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("BAD_HEADER", "packages!C1", "the header name is missing"));
    }

    @Test
    void headersInTheWrongOrderAreReportedAtEachMisplacedHeader() {
        TestWorkbook workbook = iphone();
        workbook.cell("products!B1").setCellValue("product_type");
        workbook.cell("products!C1").setCellValue("name");

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field)
                .containsExactly(tuple("BAD_HEADER", "products!B1"), tuple("BAD_HEADER", "products!C1"));
    }

    @Test
    void aMisspelledHeaderIsReported() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundle_items!D1").setCellValue("postion");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("BAD_HEADER", "bundle_items!D1", "must be position, not \"postion\""));
    }

    @Test
    void anExtraColumnIsReportedAtItsHeaderCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("attributes!D1").setCellValue("unit");

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("BAD_HEADER", "attributes!D1", "\"unit\" is not a column of this sheet"));
    }

    @Test
    void aValueRightOfTheLastColumnIsReportedAtItsCell() {
        TestWorkbook workbook = iphone();
        workbook.cell("bundles!J3").setCellValue("note");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("CELL_OUTSIDE_COLUMNS", "bundles!J3",
                "this sheet has no column here: its last column is I (position)"));
    }

    @Test
    void aValueRightOfTheLastColumnOfAnOtherwiseEmptyRowIsReported() {
        TestWorkbook workbook = iphone();
        workbook.cell("packages!E9").setCellValue("note");

        assertThat(errors(workbook.bytes())).containsExactly(new Violation("CELL_OUTSIDE_COLUMNS", "packages!E9",
                "this sheet has no column here: its last column is C (name)"));
    }

    @Test
    void anUnknownSheetIsReportedByName() {
        TestWorkbook workbook = iphone().sheet("notes", List.of("anything"));

        assertThat(errors(workbook.bytes())).containsExactly(
                new Violation("UNKNOWN_SHEET", "notes", "is not a sheet of the release workbook"));
    }

    @Test
    void aSheetNamedInADifferentCaseIsUnknownAndItsRowsAreNotRead() {
        TestWorkbook workbook = iphone().removeSheet("packages")
                .sheet("Packages", TestWorkbook.DOC_SHEETS.get("packages"))
                .row("Packages", PKG, "not a number", "iPhone 17 Blue");

        assertThat(errors(workbook.bytes())).containsExactlyInAnyOrder(
                new Violation("UNKNOWN_SHEET", "Packages", "is not a sheet of the release workbook"),
                new Violation("MISSING_SHEET", "packages", "the sheet is missing"));
    }

    @Test
    void aMissingSheetIsReportedByName() {
        TestWorkbook workbook = iphone().removeSheet("bundle_items");

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("MISSING_SHEET", "bundle_items", "the sheet is missing"));
    }

    @Test
    void bytesThatAreNotAWorkbookAreRejectedAsNotXlsx() {
        assertThat(errors("package_id,version,name\n".getBytes())).extracting(Violation::rule, Violation::field)
                .containsExactly(tuple("NOT_XLSX", null));
        assertThat(errors(new byte[0])).extracting(Violation::rule).containsExactly("NOT_XLSX");
    }

    @Test
    void aLegacyXlsWorkbookIsRejectedAsNotXlsx() throws Exception {
        ByteArrayOutputStream xls = new ByteArrayOutputStream();
        try (HSSFWorkbook workbook = new HSSFWorkbook()) {
            workbook.createSheet("packages");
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
            workbook.row("attributes", SPEC, "attribute " + i, "value");
        }

        assertThat(WorkbookReader.read(workbook.bytes()).attributes()).hasSize(10_000);
    }

    @Test
    void aSheetWithMoreThan10000RowsIsRejectedAsAWhole() {
        TestWorkbook workbook = TestWorkbook.withAllSheets();
        for (int i = 0; i < 10_001; i++) {
            workbook.row("attributes", SPEC, "attribute " + i, "value");
        }

        assertThat(errors(workbook.bytes()))
                .containsExactly(new Violation("TOO_MANY_ROWS", "attributes", "has more than 10000 rows"));
    }

    @Test
    void everyErrorInTheWorkbookIsReportedTogether() {
        TestWorkbook workbook = iphone().sheet("notes", List.of("anything")).removeSheet("attributes");
        workbook.cell("packages!B2").setCellValue(1);
        workbook.cell("products!C1").setCellValue("type");
        workbook.cell("prices!D2").setBlank();
        workbook.cell("prices!G4").setCellValue("15 Feb 2027");
        workbook.cell("bundles!E3").setCellValue("PAYMENTS");
        workbook.cell("bundles!F3").setCellValue("maybe");

        assertThat(errors(workbook.bytes())).extracting(Violation::rule, Violation::field).containsExactly(
                tuple("UNKNOWN_SHEET", "notes"),
                tuple("NOT_TEXT_CELL", "packages!B2"),
                tuple("BAD_HEADER", "products!C1"),
                tuple("MISSING_SHEET", "attributes"),
                tuple("MISSING_VALUE", "prices!D2"),
                tuple("INVALID_VALUE", "prices!G4"),
                tuple("INVALID_VALUE", "bundles!E3"),
                tuple("INVALID_VALUE", "bundles!F3"));
    }

    private static List<Violation> errors(byte[] xlsx) {
        try {
            WorkbookReader.read(xlsx);
        } catch (AdminApiException e) {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.toApiError().error()).isEqualTo("BAD_REQUEST");
            return e.toApiError().violations();
        }
        return fail("expected the workbook to be rejected");
    }
}
