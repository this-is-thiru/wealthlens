package com.thiru.wealthlens.shared.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Size;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The longest comment, note or reason a person may type with an entry (W-954). */
@Size(max = NoteLength.CHARACTERS, message = "must be at most " + NoteLength.CHARACTERS + " characters long")
@Constraint(validatedBy = {})
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface NoteLength {

    int CHARACTERS = 1000;

    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
