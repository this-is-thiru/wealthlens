package com.thiru.wealthlens.identity.auth.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Counts a new password's length the way NIST SP 800-63B Sec. 3.1.1.2 does — "Each Unicode code point SHALL be counted as a single
 * character" (item 4) — and holds it between the standard's two figures. No composition rule is added: item 5 forbids one. Absent is
 * {@code @NotBlank}'s to refuse.
 */
public class AcceptablePasswordValidator implements ConstraintValidator<AcceptablePassword, String> {

    /** Item 1: "a minimum of 15 characters in length" for a password "used as a single-factor authentication mechanism". */
    static final int FEWEST = 15;

    /** Item 2: verifiers "SHOULD permit a maximum password length of at least 64 characters"; the app permits exactly that. */
    static final int MOST = 64;

    @Override
    public boolean isValid(String password, ConstraintValidatorContext context) {
        if (password == null) {
            return true;
        }
        int characters = password.codePointCount(0, password.length());
        return characters >= FEWEST && characters <= MOST;
    }
}
