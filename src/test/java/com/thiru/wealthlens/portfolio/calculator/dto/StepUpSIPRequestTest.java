package com.thiru.wealthlens.portfolio.calculator.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.thiru.wealthlens.portfolio.calculator.dto.enums.StepUpFrequency;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A step-up SIP refuses an amount or term it cannot answer at the boundary, naming it (W-371a). */
@Tag("unit")
class StepUpSIPRequestTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void validate_whenAmountsAndMonthsAreZeroAndStepUpNegative_namesEach() {
        // Given
        StepUpSIPRequest request = new StepUpSIPRequest(0, -0.1, StepUpFrequency.MONTHLY, 0, 0);

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("initialAmount", "months", "stepUpRate", "targetAmount"), broken);
    }

    @Test
    void validate_whenEveryFieldIsUsable_breaksNothing() {
        // Given — no step-up is allowed
        StepUpSIPRequest request = new StepUpSIPRequest(5_000, 0, StepUpFrequency.YEARLY, 24, 142_000);

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of(), broken);
    }

    private static List<String> brokenFields(StepUpSIPRequest request) {
        return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }
}
