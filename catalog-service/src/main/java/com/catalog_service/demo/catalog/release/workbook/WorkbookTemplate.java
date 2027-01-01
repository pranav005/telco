package com.catalog_service.demo.catalog.release.workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * The empty release workbook of {@code GET /admin/releases/template}: a README sheet and every data
 * sheet of {@link WorkbookLayout} with its header row, the Text format on its text columns and a
 * dropdown on its fixed-value columns (docs/catalog-redesign.md, section 15).
 */
public final class WorkbookTemplate {

    private static final List<String> README = List.of(
            "Release workbook: upload it to POST /admin/releases. The upload does not read this README sheet.",
            "Keep the sheet names and each sheet's header row exactly as they are. The sheets, in order:",
            "Offering: one row per package version in the release. type is PACKAGE and subtype DEFAULT; in_sales is"
                    + " Y (customers can see and buy it) or N (hidden from customers).",
            "Bundle Offering: one row per bundle placed in a package or in another bundle. parent_id is the"
                    + " package_id of an Offering row, for a top-level bundle, or the bundle_id of another bundle,"
                    + " for a nested one.",
            "    min_select 0 makes a bundle optional, 1 or more required; an empty max_select means no upper limit.",
            "Product Offering: one row per product placed in a bundle. An empty selection means OPTIONAL.",
            "    sort_order orders a bundle's products and child bundles together, and a package's top-level bundles.",
            "Product Attributes: one row per attribute of a product in Product Offering.",
            "Pricing: one row per price version of a charge. A row with valid_to is a sale, one without it a regular"
                    + " price; a row without valid_from starts at upload time.",
            "    period and period_length are for a RECURRING charge, payment_count only for a RECURRING charge"
                    + " (empty means no fixed end), usage_unit for a USAGE charge. amount is one payment, or one"
                    + " unit of usage.",
            "Product Offering Price: one row per charge of a product; the product gets its own copy of the charge's"
                    + " Pricing rows.",
            "Number columns: version, min_select, max_select, sort_order, period_length, payment_count and amount."
                    + " Enter numbers there, not text or dates; amount has at most 2 decimals.",
            "Every other column is text and formatted as Text. A cell Excel stored as a number, date, boolean or"
                    + " formula is rejected: re-enter it as text.",
            "valid_from and valid_to are ISO-8601 text with an offset, for example 2027-01-15T10:00:00Z or"
                    + " 2027-01-15T15:30:00+05:30.",
            "type, subtype, in_sales, subscription_type, selection, charge_type, period and usage_unit have a"
                    + " dropdown with their allowed values.");

    private static final int COLUMN_WIDTH = 20 * 256;
    private static final int README_WIDTH = 120 * 256;

    private WorkbookTemplate() {
    }

    public static byte[] build() {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            DataFormat formats = workbook.createDataFormat();
            CellStyle text = workbook.createCellStyle();
            text.setDataFormat(formats.getFormat("@"));
            CellStyle amount = workbook.createCellStyle();
            amount.setDataFormat(formats.getFormat("0.00"));
            writeReadme(workbook.createSheet(WorkbookLayout.README));
            for (SheetLayout layout : WorkbookLayout.SHEETS) {
                Sheet sheet = workbook.createSheet(layout.name());
                writeHeaders(sheet, layout, text, amount);
                addDropdowns(sheet, layout);
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeReadme(Sheet sheet) {
        sheet.setColumnWidth(0, README_WIDTH);
        for (int i = 0; i < README.size(); i++) {
            sheet.createRow(i).createCell(0).setCellValue(README.get(i));
        }
    }

    /**
     * Text format on every text column, so Excel keeps what an admin types (section 13). Number
     * columns keep Excel's number format, and amount shows two decimals.
     */
    private static void writeHeaders(Sheet sheet, SheetLayout layout, CellStyle text, CellStyle amount) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < layout.columns().size(); i++) {
            String column = layout.columns().get(i);
            if (!layout.numberColumns().contains(column)) {
                sheet.setDefaultColumnStyle(i, text);
            } else if (column.equals("amount")) {
                sheet.setDefaultColumnStyle(i, amount);
            }
            sheet.setColumnWidth(i, COLUMN_WIDTH);
            header.createCell(i).setCellValue(column);
            header.getCell(i).setCellStyle(text);
        }
    }

    /** A list of the allowed values on each fixed-value column, for every data row the reader accepts. */
    private static void addDropdowns(Sheet sheet, SheetLayout layout) {
        DataValidationHelper helper = sheet.getDataValidationHelper();
        for (String column : layout.columns()) {
            List<String> allowed = layout.choices().get(column);
            if (allowed == null) {
                continue;
            }
            int index = layout.column(column);
            DataValidation dropdown = helper.createValidation(
                    helper.createExplicitListConstraint(allowed.toArray(String[]::new)),
                    new CellRangeAddressList(1, WorkbookReader.MAX_ROWS, index, index));
            // In XSSF, true keeps the in-cell dropdown arrow (it writes showDropDown="0").
            dropdown.setSuppressDropDownArrow(true);
            dropdown.setShowErrorBox(true);
            sheet.addValidationData(dropdown);
        }
    }
}
