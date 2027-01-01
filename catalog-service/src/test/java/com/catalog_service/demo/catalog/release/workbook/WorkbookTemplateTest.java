package com.catalog_service.demo.catalog.release.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTDataValidation;

/** The release workbook template (docs/catalog-redesign.md, section 15). */
class WorkbookTemplateTest {

    /** Section 15's number columns; every other column is a text column. */
    private static final Set<String> DOC_NUMBER_COLUMNS = Set.of("version", "min_select", "max_select", "sort_order",
            "period_length", "payment_count", "amount");

    /** Section 15's fixed-value columns per sheet and their allowed values, written out independently. */
    private static final Map<String, Map<String, List<String>>> DOC_DROPDOWNS = Map.of(
            "Offering", Map.of(
                    "type", List.of("PACKAGE"),
                    "subtype", List.of("DEFAULT"),
                    "in_sales", List.of("Y", "N"),
                    "subscription_type", List.of("MOBILE_VOICE", "MOBILE_DATA", "DEVICE")),
            "Bundle Offering", Map.of(
                    "type", List.of("BUNDLE"),
                    "subtype", List.of("SPECIFICATION", "PAYMENT", "SERVICE")),
            "Product Offering", Map.of(
                    "type", List.of("PRODUCT"),
                    "subtype", List.of("SPECIFICATION", "PAYMENT", "SERVICE"),
                    "selection", List.of("OPTIONAL", "DEFAULT", "MANDATORY")),
            "Product Attributes", Map.of(),
            "Pricing", Map.of(
                    "charge_type", List.of("ONE_TIME", "RECURRING", "USAGE"),
                    "period", List.of("DAY", "WEEK", "MONTH", "YEAR"),
                    "usage_unit", List.of("GB", "MB", "MINUTE", "SMS", "EVENT")),
            "Product Offering Price", Map.of());

    @Test
    void theReadmeSheetComesFirstAndDescribesEverySheet() throws IOException {
        try (XSSFWorkbook workbook = template()) {
            Sheet readme = workbook.getSheetAt(0);
            List<String> lines = new ArrayList<>();
            readme.forEach(row -> row.forEach(cell -> lines.add(cell.getStringCellValue())));

            assertThat(readme.getSheetName()).isEqualTo("README");
            // startsWith, not contains: "Bundle Offering:" contains "Offering:".
            TestWorkbook.DOC_SHEETS.keySet().forEach(name ->
                    assertThat(lines).as(name).anyMatch(line -> line.startsWith(name + ":")));
        }
    }

    /** Section 13: Excel must not turn what an admin types into numbers or dates. */
    @Test
    void textColumnsAreFormattedAsTextAndNumberColumnsAreNot() throws IOException {
        try (XSSFWorkbook workbook = template()) {
            TestWorkbook.DOC_SHEETS.forEach((name, headers) -> {
                Sheet sheet = workbook.getSheet(name);
                for (int column = 0; column < headers.size(); column++) {
                    String format = sheet.getColumnStyle(column).getDataFormatString();
                    String described = name + " column " + headers.get(column);
                    if (DOC_NUMBER_COLUMNS.contains(headers.get(column))) {
                        assertThat(format).as(described).isNotEqualTo("@");
                    } else {
                        assertThat(format).as(described).isEqualTo("@");
                    }
                }
            });
        }
    }

    @Test
    void eachFixedValueColumnHasADropdownOfExactlyItsAllowedValuesForRows2To10001() throws IOException {
        try (XSSFWorkbook workbook = template()) {
            DOC_DROPDOWNS.forEach((name, expected) -> {
                XSSFSheet sheet = workbook.getSheet(name);
                List<String> headers = TestWorkbook.DOC_SHEETS.get(name);
                Map<String, List<String>> dropdowns = new HashMap<>();
                for (DataValidation validation : sheet.getDataValidations()) {
                    CellRangeAddress[] regions = validation.getRegions().getCellRangeAddresses();
                    assertThat(regions).as(name).hasSize(1);
                    CellRangeAddress region = regions[0];
                    assertThat(region.getFirstColumn()).as(name).isEqualTo(region.getLastColumn());
                    assertThat(region.getFirstRow()).as(name).isEqualTo(1);
                    assertThat(region.getLastRow()).as(name).isEqualTo(10_000);
                    assertThat(validation.getShowErrorBox()).as(name).isTrue();
                    dropdowns.put(headers.get(region.getFirstColumn()),
                            List.of(validation.getValidationConstraint().getExplicitListValues()));
                }

                assertThat(dropdowns).as(name).isEqualTo(expected);
                // OOXML showDropDown="1" hides the in-cell arrow (POI's setter reads the other way), so it must be off.
                CTDataValidation[] xmlValidations = sheet.getCTWorksheet().isSetDataValidations()
                        ? sheet.getCTWorksheet().getDataValidations().getDataValidationArray()
                        : new CTDataValidation[0];
                for (CTDataValidation xml : xmlValidations) {
                    assertThat(xml.getShowDropDown()).as(name + " shows the dropdown arrow").isFalse();
                }
            });
        }
    }

    private static XSSFWorkbook template() throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(WorkbookTemplate.build()));
    }
}
