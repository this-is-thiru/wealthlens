package com.thiru.wealthlens.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.shared.exception.FieldFault.Reason;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.validation.FieldError;

/** Each constraint a request type carries has its code (W-908); one added later without a code reads as not valid. */
@Tag("unit")
class FieldFaultTest {

    private static FieldFault broken(String constraint) {
        String[] codes = constraint == null ? null : new String[] {constraint + ".loan.months", constraint};
        return FieldFault.of(new FieldError("loan", "months", "hunter2", false, codes, null, "must fit"));
    }

    @ParameterizedTest
    @CsvSource({"NotNull, MISSING", "NotBlank, MISSING", "NotEmpty, MISSING", "Min, TOO_SMALL", "DecimalMin, TOO_SMALL", "Positive, TOO_SMALL",
            "PositiveOrZero, TOO_SMALL", "Max, TOO_LARGE", "DecimalMax, TOO_LARGE", "Digits, TOO_MANY_DIGITS", "Size, TOO_LONG", "EntryDate, TOO_EARLY",
            "AcceptablePassword, NOT_VALID"})
    void of_whenAConstraintIsBroken_givesItsCode(String constraint, Reason reason) {
        assertThat(broken(constraint).reason()).isEqualTo(reason);
    }

    @Test
    void of_whenNoConstraintIsNamed_isNotValidAndNeverHoldsTheValueSent() {
        // When
        FieldFault fault = broken(null);

        // Then
        assertThat(fault.reason()).isEqualTo(Reason.NOT_VALID);
        assertThat(fault.toString()).doesNotContain("hunter2");
        assertThat(fault.sentence("Field")).isEqualTo("Field 'months' must fit");
    }
}
