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

/** Builds release workbooks in memory for tests, with text cells unless a test sets otherwise. */
public final class TestWorkbook {

    /** The sheets and headers of docs/catalog-redesign.md, section 15, written out independently. */
    public static final Map<String, List<String>> DOC_SHEETS = new LinkedHashMap<>();

    static {
        DOC_SHEETS.put("packages", List.of("package_id", "version", "name"));
        DOC_SHEETS.put("products", List.of("product_id", "name", "product_type"));
        DOC_SHEETS.put("attributes", List.of("product_id", "name", "value"));
        DOC_SHEETS.put("prices", List.of("product_id", "charge_type", "amount", "currency", "installments",
                "valid_from", "valid_to"));
        DOC_SHEETS.put("bundles", List.of("package_id", "bundle_id", "parent_bundle_id", "name", "bundle_type",
                "required", "min_select", "max_select", "position"));
        DOC_SHEETS.put("bundle_items", List.of("package_id", "bundle_id", "product_id", "position", "selection"));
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
        appendRow(workbook.createSheet(name), headers.toArray(String[]::new));
        return this;
    }

    /** Appends a row of text cells; a null value leaves its cell out. */
    TestWorkbook row(String sheet, String... values) {
        appendRow(workbook.getSheet(sheet), values);
        return this;
    }

    TestWorkbook removeSheet(String name) {
        workbook.removeSheetAt(workbook.getSheetIndex(name));
        return this;
    }

    /** The cell at a reference such as {@code prices!C2}, created if absent. */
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

    private static void appendRow(Sheet sheet, String... values) {
        Row row = sheet.createRow(sheet.getPhysicalNumberOfRows() == 0 ? 0 : sheet.getLastRowNum() + 1);
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                row.createCell(i).setCellValue(values[i]);
            }
        }
    }
}
