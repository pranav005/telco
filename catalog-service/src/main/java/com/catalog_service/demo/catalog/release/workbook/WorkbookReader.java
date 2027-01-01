package com.catalog_service.demo.catalog.release.workbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * Turns an uploaded release workbook into typed rows, or rejects it with every 400 error of
 * docs/catalog-redesign.md section 15 at once. Each error's {@code field} is the sheet, or the
 * sheet and cell in A1 notation ({@code bundles!G7}). Values are only parsed here: ranges and
 * rules such as {@code version >= 1} are checked later, on the package definitions.
 */
public final class WorkbookReader {

    static final String NOT_XLSX = "NOT_XLSX";
    static final String FILE_TOO_LARGE = "FILE_TOO_LARGE";
    static final String TOO_MANY_ROWS = "TOO_MANY_ROWS";
    static final String UNKNOWN_SHEET = "UNKNOWN_SHEET";
    static final String MISSING_SHEET = "MISSING_SHEET";
    static final String BAD_HEADER = "BAD_HEADER";
    static final String NOT_TEXT_CELL = "NOT_TEXT_CELL";
    static final String INVALID_VALUE = "INVALID_VALUE";
    static final String MISSING_VALUE = "MISSING_VALUE";
    static final String CELL_OUTSIDE_COLUMNS = "CELL_OUTSIDE_COLUMNS";

    static final int MAX_BYTES = 5 * 1024 * 1024;
    static final int MAX_ROWS = 10_000;

    private static final String MALFORMED = "The workbook is malformed";

    private WorkbookReader() {
    }

    public static WorkbookRows read(byte[] xlsx) {
        if (xlsx.length > MAX_BYTES) {
            throw fileError(FILE_TOO_LARGE, "the file is larger than 5 MB");
        }
        try (Workbook workbook = open(xlsx)) {
            List<Violation> errors = new ArrayList<>();
            checkSheetNames(workbook, errors);
            WorkbookRows rows = new WorkbookRows(
                    readSheet(workbook, WorkbookLayout.PACKAGES, errors, WorkbookReader::packageRow),
                    readSheet(workbook, WorkbookLayout.PRODUCTS, errors, WorkbookReader::productRow),
                    readSheet(workbook, WorkbookLayout.ATTRIBUTES, errors, WorkbookReader::attributeRow),
                    readSheet(workbook, WorkbookLayout.PRICES, errors, WorkbookReader::priceRow),
                    readSheet(workbook, WorkbookLayout.BUNDLES, errors, WorkbookReader::bundleRow),
                    readSheet(workbook, WorkbookLayout.BUNDLE_ITEMS, errors, WorkbookReader::bundleItemRow));
            if (!errors.isEmpty()) {
                throw AdminApiException.badRequest(MALFORMED, errors);
            }
            return rows;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Workbook open(byte[] xlsx) {
        try {
            return new XSSFWorkbook(new ByteArrayInputStream(xlsx));
        } catch (IOException | RuntimeException e) {
            // POI signals "not a zip / not OOXML / empty" with assorted runtime exceptions.
            throw fileError(NOT_XLSX, "the file is not an .xlsx workbook");
        }
    }

    private static void checkSheetNames(Workbook workbook, List<Violation> errors) {
        for (Sheet sheet : workbook) {
            String name = sheet.getSheetName();
            boolean known = name.equals(WorkbookLayout.INSTRUCTIONS)
                    || WorkbookLayout.SHEETS.stream().anyMatch(layout -> layout.name().equals(name));
            if (!known) {
                errors.add(new Violation(UNKNOWN_SHEET, name, "is not a sheet of the release workbook"));
            }
        }
    }

    private static <T> List<T> readSheet(Workbook workbook, SheetLayout layout, List<Violation> errors,
            Function<RowCells, T> parse) {
        Sheet sheet = null;
        for (Sheet candidate : workbook) {
            if (candidate.getSheetName().equals(layout.name())) {
                sheet = candidate;
            }
        }
        if (sheet == null) {
            errors.add(new Violation(MISSING_SHEET, layout.name(), "the sheet is missing"));
            return List.of();
        }
        // Columns are read by position, so rows under a wrong header are not read at all.
        if (!checkHeaders(sheet, layout, errors)) {
            return List.of();
        }
        List<Row> dataRows = new ArrayList<>();
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            checkNothingOutsideColumns(sheet.getRow(i), layout, errors);
            if (!RowCells.isBlank(sheet.getRow(i), layout.columns().size())) {
                dataRows.add(sheet.getRow(i));
            }
        }
        if (dataRows.size() > MAX_ROWS) {
            errors.add(new Violation(TOO_MANY_ROWS, layout.name(), "has more than " + MAX_ROWS + " rows"));
            return List.of();
        }
        List<T> rows = new ArrayList<>();
        for (Row row : dataRows) {
            rows.add(parse.apply(new RowCells(layout, row, errors)));
        }
        return rows;
    }

    private static boolean checkHeaders(Sheet sheet, SheetLayout layout, List<Violation> errors) {
        Row header = sheet.getRow(0);
        List<String> expected = layout.columns();
        int width = Math.max(expected.size(), header == null ? 0 : header.getLastCellNum());
        DataFormatter formatter = new DataFormatter();
        boolean ok = true;
        for (int i = 0; i < width; i++) {
            String want = i < expected.size() ? expected.get(i) : "";
            String got = header == null ? "" : formatter.formatCellValue(header.getCell(i)).strip();
            if (!got.equals(want)) {
                String cell = layout.name() + "!" + CellReference.convertNumToColString(i) + "1";
                errors.add(new Violation(BAD_HEADER, cell, headerMessage(want, got)));
                ok = false;
            }
        }
        return ok;
    }

    /** A value in a column without a header would be lost without a word, so it is an error. */
    private static void checkNothingOutsideColumns(Row row, SheetLayout layout, List<Violation> errors) {
        int columns = layout.columns().size();
        for (int i = columns; row != null && i < row.getLastCellNum(); i++) {
            if (!RowCells.isEmpty(row.getCell(i))) {
                String cell = layout.name() + "!" + CellReference.convertNumToColString(i) + (row.getRowNum() + 1);
                String last = CellReference.convertNumToColString(columns - 1)
                        + " (" + layout.columns().get(columns - 1) + ")";
                errors.add(new Violation(CELL_OUTSIDE_COLUMNS, cell,
                        "this sheet has no column here: its last column is " + last));
            }
        }
    }

    private static String headerMessage(String want, String got) {
        if (want.isEmpty()) {
            return "\"" + got + "\" is not a column of this sheet";
        }
        return got.isEmpty() ? "the header " + want + " is missing" : "must be " + want + ", not \"" + got + "\"";
    }

    private static AdminApiException fileError(String rule, String message) {
        return AdminApiException.badRequest(MALFORMED, List.of(new Violation(rule, null, message)));
    }

    private static PackageRow packageRow(RowCells cells) {
        return new PackageRow(cells.rowNumber(), cells.text("package_id"), cells.integer("version"),
                cells.text("name"));
    }

    private static ProductRow productRow(RowCells cells) {
        return new ProductRow(cells.rowNumber(), cells.text("product_id"), cells.text("name"),
                cells.enumValue("product_type", CatalogProductType.class, true));
    }

    private static AttributeRow attributeRow(RowCells cells) {
        return new AttributeRow(cells.rowNumber(), cells.text("product_id"), cells.text("name"),
                cells.text("value"));
    }

    private static PriceRow priceRow(RowCells cells) {
        return new PriceRow(cells.rowNumber(), cells.text("product_id"),
                cells.enumValue("charge_type", ChargeType.class, true), cells.amount("amount"),
                cells.text("currency"), cells.optionalInteger("installments"),
                cells.optionalInstant("valid_from"), cells.optionalInstant("valid_to"));
    }

    private static BundleRow bundleRow(RowCells cells) {
        return new BundleRow(cells.rowNumber(), cells.text("package_id"), cells.text("bundle_id"),
                cells.optionalText("parent_bundle_id"), cells.text("name"),
                cells.enumValue("bundle_type", BundleType.class, true), cells.bool("required"),
                cells.integer("min_select"), cells.optionalInteger("max_select"), cells.integer("position"));
    }

    private static BundleItemRow bundleItemRow(RowCells cells) {
        ProductSelection selection = cells.enumValue("selection", ProductSelection.class, false);
        return new BundleItemRow(cells.rowNumber(), cells.text("package_id"), cells.text("bundle_id"),
                cells.text("product_id"), cells.integer("position"),
                selection == null ? ProductSelection.OPTIONAL : selection);
    }
}
