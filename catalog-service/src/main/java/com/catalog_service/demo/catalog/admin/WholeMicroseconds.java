package com.catalog_service.demo.catalog.admin;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Instant;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * The instant has no part smaller than a microsecond, the precision of Postgres
 * {@code timestamptz}, so the value compared in Java is the value stored. {@code null} is valid.
 */
@Documented
@Constraint(validatedBy = WholeMicroseconds.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface WholeMicroseconds {

    String MESSAGE = "must not have a part smaller than a microsecond";

    String message() default MESSAGE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<WholeMicroseconds, Instant> {
        @Override
        public boolean isValid(Instant value, ConstraintValidatorContext context) {
            return value == null || isWhole(value);
        }

        /** True when {@code value} has no part smaller than a microsecond. */
        public static boolean isWhole(Instant value) {
            return value.getNano() % 1_000 == 0;
        }
    }
}
