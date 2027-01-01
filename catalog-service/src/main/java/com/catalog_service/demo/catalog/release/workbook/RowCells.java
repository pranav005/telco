package com.catalog_service.demo.catalog.release.workbook;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;

import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * Reads the cells of one data row by column name. A cell that is not text, is missing or doesn't
 * parse adds a {@link Violation} and reads as null, so one pass finds every error.
 */
final class RowCells {

    private final SheetLayout layout;
    private final Row row;
    private final List<Violation> errors;

    RowCells(SheetLayout layout, Row row, List<Violation> errors) {
        this.layout = layout;
        this.row = row;
        this.errors = errors;
    }

    int rowNumber() {
        return row.getRowNum() + 1;
    }

    String text(String column) {
        return value(column, true);
    }

    String optionalText(String column) {
        return value(column, false);
    }

    Integer integer(String column) {
        return parse(column, true, Integer::valueOf, "must be a whole number");
    }

    Integer optionalInteger(String column) {
        return parse(column, false, Integer::valueOf, "must be a whole number");
    }

    BigDecimal amount(String column) {
        return parse(column, true, RowCells::toAmount, "must be a decimal number with at most 2 decimals");
    }

    Boolean bool(String column) {
        return parse(column, true, RowCells::toBoolean, "must be true or false");
    }

    <E extends Enum<E>> E enumValue(String column, Class<E> type, boolean required) {
        String allowed = "must be one of " + Arrays.toString(type.getEnumConstants());
        return parse(column, required, value -> Enum.valueOf(type, value), allowed);
    }

    Instant optionalInstant(String column) {
        return parse(column, false, value -> OffsetDateTime.parse(value).toInstant(),
                "must be an ISO-8601 instant with an offset, for example 2027-01-15T10:00:00Z");
    }

    /** True when no cell of the row's columns has a value. */
    static boolean isBlank(Row row, int columns) {
        for (int i = 0; row != null && i < columns; i++) {
            if (!isEmpty(row.getCell(i))) {
                return false;
            }
        }
        return true;
    }

    private <T> T parse(String column, boolean required, Function<String, T> parser, String rule) {
        String value = value(column, required);
        if (value == null) {
            return null;
        }
        try {
            return parser.apply(value);
        } catch (IllegalArgumentException | DateTimeException e) {
            error(WorkbookReader.INVALID_VALUE, column, "\"" + value + "\" " + rule);
            return null;
        }
    }

    /** The trimmed text of a cell, or null when it is empty or not text. */
    private String value(String column, boolean required) {
        Cell cell = row.getCell(layout.column(column));
        if (isEmpty(cell)) {
            if (required) {
                error(WorkbookReader.MISSING_VALUE, column, column + " is required");
            }
            return null;
        }
        if (cell.getCellType() != CellType.STRING) {
            error(WorkbookReader.NOT_TEXT_CELL, column, "Excel stored this cell as " + kind(cell) + "; re-enter it as text");
            return null;
        }
        return cell.getStringCellValue().strip();
    }

    private void error(String rule, String column, String message) {
        String cell = CellReference.convertNumToColString(layout.column(column)) + rowNumber();
        errors.add(new Violation(rule, layout.name() + "!" + cell, message));
    }

    private static boolean isEmpty(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK
                || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank());
    }

    private static String kind(Cell cell) {
        return switch (cell.getCellType()) {
            case NUMERIC -> DateUtil.isCellDateFormatted(cell) ? "a date" : "a number";
            case BOOLEAN -> "a boolean";
            case FORMULA -> "a formula";
            default -> "an error value";
        };
    }

    private static BigDecimal toAmount(String value) {
        BigDecimal amount = new BigDecimal(value);
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("more than 2 decimals");
        }
        return amount;
    }

    private static Boolean toBoolean(String value) {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(value);
        };
    }
}
