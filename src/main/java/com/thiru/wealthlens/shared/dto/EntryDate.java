package com.thiru.wealthlens.shared.dto;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/** A date a person enters is not before 1900 (W-952), so a slip such as the year 0202 is refused. It is no legal date. */
@Constraint(validatedBy = EntryDate.NotTooEarly.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface EntryDate {

    LocalDate EARLIEST = LocalDate.of(1900, 1, 1);

    String NEEDS = "must be 1900-01-01 or later";

    String message() default NEEDS;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** A missing date is another constraint's to refuse. */
    class NotTooEarly implements ConstraintValidator<EntryDate, LocalDate> {

        @Override
        public boolean isValid(LocalDate date, ConstraintValidatorContext context) {
            return date == null || !date.isBefore(EARLIEST);
        }
    }
}
