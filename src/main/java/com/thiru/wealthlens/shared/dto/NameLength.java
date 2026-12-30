package com.thiru.wealthlens.shared.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Size;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The longest name a person may type for someone or something of theirs (W-909), so no page has to show thousands of letters. */
@Size(max = NameLength.CHARACTERS, message = "must be at most " + NameLength.CHARACTERS + " characters long")
@Constraint(validatedBy = {})
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface NameLength {

    int CHARACTERS = 200;

    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
