package com.catalog_service.demo.catalog.release.workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * The empty release workbook of {@code GET /admin/releases/template}: an instructions sheet and
 * every data sheet of {@link WorkbookLayout} with its header row.
 */
public final class WorkbookTemplate {

    private static final List<String> INSTRUCTIONS = List.of(
            "Each sheet holds one kind of row. Keep the sheet names and the header row exactly as they are.",
            "packages: one row per package version in this release.",
            "products: one row per product this release creates.",
            "attributes: one row per attribute of a product in the products sheet.",
            "prices: one row per price of a product in the products sheet; with valid_to it is a sale.",
            "bundles: one row per bundle in a package's tree; parent_bundle_id is empty for a top-level bundle.",
            "bundle_items: one row per product in a bundle of a package.",
            "Every cell is text. A cell Excel stored as a number, date or boolean is rejected.",
            "Dates are ISO-8601 with an offset, for example 2027-01-15T10:00:00Z or 2027-01-15T15:30:00+05:30.",
            "required is true or false. An empty selection means OPTIONAL; an empty max_select means no upper limit.");

    private static final int COLUMN_WIDTH = 20 * 256;

    private WorkbookTemplate() {
    }

    public static byte[] build() {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle text = workbook.createCellStyle();
            text.setDataFormat(workbook.createDataFormat().getFormat("@"));
            writeInstructions(workbook.createSheet(WorkbookLayout.INSTRUCTIONS));
            for (SheetLayout layout : WorkbookLayout.SHEETS) {
                writeHeaders(workbook.createSheet(layout.name()), layout.columns(), text);
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeInstructions(Sheet sheet) {
        for (int i = 0; i < INSTRUCTIONS.size(); i++) {
            sheet.createRow(i).createCell(0).setCellValue(INSTRUCTIONS.get(i));
        }
    }

    /** Text format on the whole column, so Excel keeps what an admin types (section 13). */
    private static void writeHeaders(Sheet sheet, List<String> columns, CellStyle text) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < columns.size(); i++) {
            sheet.setDefaultColumnStyle(i, text);
            sheet.setColumnWidth(i, COLUMN_WIDTH);
            header.createCell(i).setCellValue(columns.get(i));
            header.getCell(i).setCellStyle(text);
        }
    }
}
