package com.catalog_service.demo.catalog.admin;

import java.sql.SQLException;

/** Reads the Postgres error behind a failed database call. */
public final class DatabaseErrors {

    /** SQLSTATE exclusion_violation. */
    public static final String EXCLUSION_VIOLATION = "23P01";

    private DatabaseErrors() {
    }

    /** The SQLSTATE of the first {@link SQLException} in the cause chain, or null. */
    public static String sqlState(Throwable e) {
        SQLException sql = find(e, SQLException.class);
        return sql == null ? null : sql.getSQLState();
    }

    private static <T extends Throwable> T find(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}
