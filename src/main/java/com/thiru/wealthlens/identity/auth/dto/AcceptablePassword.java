package com.thiru.wealthlens.identity.auth.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A password the app will store: one chosen at registration or as a new password (W-380f). A password is the app's only sign-in
 * factor, so its length follows what NIST SP 800-63B requires of a single factor; the rule is in
 * {@link AcceptablePasswordValidator}. A password presented to sign in, or as the current one, is never checked against it: an
 * account's password meets the rule at its next change.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = AcceptablePasswordValidator.class)
public @interface AcceptablePassword {

    String message() default "must be from " + AcceptablePasswordValidator.FEWEST + " to " + AcceptablePasswordValidator.MOST
            + " characters long";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
