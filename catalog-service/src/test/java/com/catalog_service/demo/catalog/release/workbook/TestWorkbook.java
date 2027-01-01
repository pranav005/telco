package com.catalog_service.demo.catalog.release.workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Builds release workbooks in memory for tests, with text and number cells as a test writes them. */
public final class TestWorkbook {

    /** The sheets and headers of docs/catalog-redesign.md, section 15, written out independently. */
    public static final Map<String, List<String>> DOC_SHEETS = new LinkedHashMap<>();

    static {
        DOC_SHEETS.put("Offering", List.of("package_id", "type", "subtype", "name", "version", "in_sales",
                "subscription_type"));
        DOC_SHEETS.put("Bundle Offering", List.of("parent_id", "bundle_id", "type", "subtype", "name", "min_select",
                "max_select", "sort_order"));
        DOC_SHEETS.put("Product Offering", List.of("bundle_id", "product_id", "type", "subtype", "name", "selection",
                "sort_order"));
        DOC_SHEETS.put("Product Attributes", List.of("product_id", "attribute_name", "attribute_value"));
        DOC_SHEETS.put("Pricing", List.of("charge_id", "charge_type", "period", "period_length", "payment_count",
                "usage_unit", "amount", "currency", "valid_from", "valid_to"));
        DOC_SHEETS.put("Product Offering Price", List.of("product_id", "charge_id"));
    }

    private final XSSFWorkbook workbook = new XSSFWorkbook();

    private TestWorkbook() {
    }

    /** Every data sheet with its documented header row and no data. */
    static TestWorkbook withAllSheets() {
        TestWorkbook test = new TestWorkbook();
        DOC_SHEETS.forEach(test::sheet);
        return test;
    }

    /** Adds a sheet with the given header row. */
    TestWorkbook sheet(String name, List<String> headers) {
        appendRow(workbook.createSheet(name), headers.toArray());
        return this;
    }

    /**
     * Appends a row: a {@link String} becomes a text cell, a {@link Number} a number cell, and a null
     * value leaves its cell out.
     */
    TestWorkbook row(String sheet, Object... values) {
        appendRow(workbook.getSheet(sheet), values);
        return this;
    }

    TestWorkbook removeSheet(String name) {
        workbook.removeSheetAt(workbook.getSheetIndex(name));
        return this;
    }

    /** The cell at a reference such as {@code Pricing!G2} or {@code 'Bundle Offering'!F3}, created if absent. */
    Cell cell(String reference) {
        CellReference ref = new CellReference(reference);
        Sheet sheet = workbook.getSheet(ref.getSheetName());
        Row row = sheet.getRow(ref.getRow()) != null ? sheet.getRow(ref.getRow()) : sheet.createRow(ref.getRow());
        return row.getCell(ref.getCol()) != null ? row.getCell(ref.getCol()) : row.createCell(ref.getCol());
    }

    XSSFWorkbook workbook() {
        return workbook;
    }

    byte[] bytes() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void appendRow(Sheet sheet, Object... values) {
        Row row = sheet.createRow(sheet.getPhysicalNumberOfRows() == 0 ? 0 : sheet.getLastRowNum() + 1);
        for (int i = 0; i < values.length; i++) {
            switch (values[i]) {
                case null -> { }
                case String text -> row.createCell(i).setCellValue(text);
                case Number number -> row.createCell(i).setCellValue(number.doubleValue());
                default -> throw new IllegalArgumentException("not a cell value: " + values[i]);
            }
        }
    }
}
