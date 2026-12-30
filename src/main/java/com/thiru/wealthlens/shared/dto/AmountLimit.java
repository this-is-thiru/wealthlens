package com.thiru.wealthlens.shared.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.DecimalMax;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The largest quantity, price or amount an entry may have (W-952): one lakh crore, far past any real one, so a larger one is a slip. */
@DecimalMax(value = "" + AmountLimit.LARGEST, message = "must be at most " + AmountLimit.LARGEST)
@Constraint(validatedBy = {})
@Target({ElementType.FIELD, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface AmountLimit {

    long LARGEST = 1_000_000_000_000L;

    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
