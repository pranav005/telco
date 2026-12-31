package com.catalog_service.demo.catalog.admin;

import java.sql.SQLException;

import org.hibernate.exception.ConstraintViolationException;

/** Reads the Postgres error behind a failed database call. */
public final class DatabaseErrors {

    /** SQLSTATE unique_violation. */
    public static final String UNIQUE_VIOLATION = "23505";
    /** SQLSTATE exclusion_violation. */
    public static final String EXCLUSION_VIOLATION = "23P01";
    /** SQLSTATE deadlock_detected. */
    public static final String DEADLOCK_DETECTED = "40P01";
    /** SQLSTATE serialization_failure. */
    public static final String SERIALIZATION_FAILURE = "40001";

    private DatabaseErrors() {
    }

    /** The SQLSTATE of the first {@link SQLException} in the cause chain, or null. */
    public static String sqlState(Throwable e) {
        SQLException sql = find(e, SQLException.class);
        return sql == null ? null : sql.getSQLState();
    }

    /** Whether {@code e} is a unique violation of the named constraint. */
    public static boolean isUniqueViolationOf(Throwable e, String constraint) {
        ConstraintViolationException hibernate = find(e, ConstraintViolationException.class);
        return UNIQUE_VIOLATION.equals(sqlState(e)) && hibernate != null
                && constraint.equals(hibernate.getConstraintName());
    }

    public static <T extends Throwable> T find(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}
