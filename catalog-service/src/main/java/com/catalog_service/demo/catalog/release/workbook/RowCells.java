package com.catalog_service.demo.catalog.release.workbook;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.poi.ss.formula.SheetNameFormatter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;

import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.admin.WholeMicroseconds;
import com.catalog_service.demo.catalog.release.workbook.WorkbookLayout.SheetLayout;

/**
 * Reads the cells of one data row by column name. Text columns accept only text cells and number
 * columns only number cells (section 15). The {@link SheetLayout} is the one place that says which
 * columns are numbers and which values a fixed-value column allows, because the template is built
 * from it too; reading a column as the other kind, or an enum whose values differ from the
 * layout's, is a programming error and throws. A cell of the wrong kind, a missing cell, or a value
 * that doesn't parse or is outside its column's range or length adds a {@link Violation} and reads as
 * null, so one pass finds every error.
 */
final class RowCells {

    /** {@code numeric(12,2)}: 12 digits, 2 of them decimals. */
    private static final int AMOUNT_INTEGER_DIGITS = 10;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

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

    /** Required text of at most {@code maxLength} characters, the size of its column in the database. */
    String text(String column, int maxLength) {
        String value = value(column, true);
        if (value == null) {
            return null;
        }
        int length = value.codePointCount(0, value.length());
        if (length > maxLength) {
            error(WorkbookReader.INVALID_VALUE, column, "must be at most " + maxLength + " characters, not " + length);
            return null;
        }
        return value;
    }

    /** A required ISO 4217 currency code, checked as {@code AddPriceRequest} checks it. */
    String currency(String column) {
        return parse(column, true, value -> {
            if (!CURRENCY.matcher(value).matches()) {
                throw new IllegalArgumentException(value);
            }
            return value;
        }, "must be a three-letter upper-case ISO 4217 code");
    }

    /** The text of a required fixed-value column, which must be one of the layout's choices for it. */
    String choice(String column) {
        List<String> allowed = layout.choices().get(column);
        String rule = allowed.size() == 1 ? "must be " + allowed.get(0) : "must be one of " + allowed;
        return parse(column, true, value -> {
            if (!allowed.contains(value)) {
                throw new IllegalArgumentException(value);
            }
            return value;
        }, rule);
    }

    <E extends Enum<E>> E enumValue(String column, Class<E> type, boolean required) {
        List<String> names = Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
        if (!names.equals(layout.choices().get(column))) {
            throw new IllegalArgumentException(layout.name() + " lists other values for " + column + " than " + type);
        }
        String allowed = "must be one of " + Arrays.toString(type.getEnumConstants());
        return parse(column, required, value -> Enum.valueOf(type, value), allowed);
    }

    /**
     * An optional ISO-8601 instant in whole microseconds, the precision of {@code timestamptz}, so the
     * instants compared across rows are the ones stored ({@link WholeMicroseconds}).
     */
    Instant optionalInstant(String column) {
        Instant instant = parse(column, false, value -> OffsetDateTime.parse(value).toInstant(),
                "must be an ISO-8601 instant with an offset, for example 2027-01-15T10:00:00Z");
        if (instant != null && !WholeMicroseconds.Validator.isWhole(instant)) {
            // Quote the text as typed, as every other INVALID_VALUE does, not the instant in UTC.
            error(WorkbookReader.INVALID_VALUE, column, "\"" + value(column, false) + "\" " + WholeMicroseconds.MESSAGE);
            return null;
        }
        return instant;
    }

    Integer integer(String column) {
        return toInteger(column, number(column, true), Integer.MIN_VALUE);
    }

    Integer integer(String column, int min) {
        return toInteger(column, number(column, true), min);
    }

    Integer optionalInteger(String column, int min) {
        return toInteger(column, number(column, false), min);
    }

    /**
     * An amount of money that fits {@code numeric(12,2)} and is not negative. Excel stores a number
     * cell as a binary double; {@link BigDecimal#valueOf} reads it as the shortest decimal for that
     * double, so 4999.99 reads as 4999.99.
     */
    BigDecimal amount(String column) {
        Double number = number(column, true);
        if (number == null) {
            return null;
        }
        BigDecimal amount = BigDecimal.valueOf(number);
        String value = "\"" + amount.stripTrailingZeros().toPlainString() + "\"";
        if (amount.stripTrailingZeros().scale() > 2) {
            error(WorkbookReader.INVALID_VALUE, column, "\"" + amount.toPlainString() + "\" must have at most 2 decimals");
            return null;
        }
        if (amount.signum() < 0) {
            error(WorkbookReader.INVALID_VALUE, column, value + " must be at least 0");
            return null;
        }
        amount = amount.setScale(2, RoundingMode.UNNECESSARY);
        if (amount.precision() - amount.scale() > AMOUNT_INTEGER_DIGITS) {
            error(WorkbookReader.INVALID_VALUE, column,
                    value + " must have at most " + AMOUNT_INTEGER_DIGITS + " digits before the decimal point");
            return null;
        }
        return amount;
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

    /** A cell in A1 notation with its sheet, quoted as Excel writes it: {@code 'Bundle Offering'!F7}. */
    static String reference(String sheet, int rowIndex, int columnIndex) {
        return new CellReference(sheet, rowIndex, columnIndex, false, false).formatAsString();
    }

    /**
     * A whole row in Excel's notation with its sheet, quoted as Excel writes it:
     * {@code 'Bundle Offering'!7:7}. {@code rowNumber} is 1-based, as in the row records.
     */
    static String rowReference(String sheet, int rowNumber) {
        return SheetNameFormatter.format(sheet) + "!" + rowNumber + ":" + rowNumber;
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

    /** The stripped text of a cell, or null when it is empty or not text. */
    private String value(String column, boolean required) {
        if (layout.numberColumns().contains(column)) {
            throw new IllegalArgumentException(layout.name() + " lists " + column + " as a number column");
        }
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

    /** The value of a number cell, or null when it is empty or not a number. */
    private Double number(String column, boolean required) {
        if (!layout.numberColumns().contains(column)) {
            throw new IllegalArgumentException(layout.name() + " lists " + column + " as a text column");
        }
        Cell cell = row.getCell(layout.column(column));
        if (isEmpty(cell)) {
            if (required) {
                error(WorkbookReader.MISSING_VALUE, column, column + " is required");
            }
            return null;
        }
        if (cell.getCellType() != CellType.NUMERIC || DateUtil.isCellDateFormatted(cell)) {
            error(WorkbookReader.NOT_NUMBER_CELL, column, "Excel stored this cell as " + kind(cell) + "; enter a number");
            return null;
        }
        return cell.getNumericCellValue();
    }

    private Integer toInteger(String column, Double number, int min) {
        if (number == null) {
            return null;
        }
        String value = "\"" + BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() + "\"";
        if (number != Math.rint(number)) {
            error(WorkbookReader.INVALID_VALUE, column, value + " must be a whole number");
            return null;
        }
        if (number < min || number > Integer.MAX_VALUE) {
            error(WorkbookReader.INVALID_VALUE, column, value + " must be a whole number from " + min
                    + " to " + Integer.MAX_VALUE);
            return null;
        }
        return number.intValue();
    }

    private void error(String rule, String column, String message) {
        errors.add(new Violation(rule, reference(layout.name(), row.getRowNum(), layout.column(column)), message));
    }

    static boolean isEmpty(Cell cell) {
        return cell == null || cell.getCellType() == CellType.BLANK
                || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank());
    }

    private static String kind(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> "text";
            case NUMERIC -> DateUtil.isCellDateFormatted(cell) ? "a date" : "a number";
            case BOOLEAN -> "a boolean";
            case FORMULA -> "a formula";
            default -> "an error value";
        };
    }
}
