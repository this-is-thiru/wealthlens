package com.thiru.wealthlens.portfolio.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A property sale refuses a missing field at the boundary, naming it (W-386i). */
@Tag("unit")
class PropertySaleRequestTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void validate_whenNothingIsGiven_namesEveryRequiredField() {
        // Given
        PropertySaleRequest request = new PropertySaleRequest();

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("acquiredOn", "considerationRupees", "costRupees", "propertyName", "stampDutyValueRupees",
                "transferredOn"), broken);
    }

    @Test
    void validate_whenTheExpenseMapsAreNull_namesThem() {
        // Given
        PropertySaleRequest request = complete();
        request.setAcquisitionExpenses(null);
        request.setTransferExpenses(null);

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("acquisitionExpenses", "transferExpenses"), broken);
    }

    @Test
    void validate_whenAnAgreementIsIncomplete_namesItsFields() {
        // Given — W-088g6b: an agreement with no date, no value, and a payment with no date, amount or mode
        PropertySaleRequest request = complete();
        request.setAgreement(new PropertyAgreement(null, 0, List.of(new PropertyPayment(null, 0, null))));

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("agreement.agreedOn", "agreement.payments[0].mode", "agreement.payments[0].paidOn",
                "agreement.payments[0].rupees", "agreement.stampDutyValueRupees"), broken);
    }

    @Test
    void validate_whenEveryFieldIsGiven_breaksNothing() {
        // Given
        PropertySaleRequest request = complete();

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of(), broken);
    }

    private static PropertySaleRequest complete() {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Flat 4B");
        request.setAcquiredOn(LocalDate.of(2015, 6, 1));
        request.setCostRupees(4_000_000);
        request.setTransferredOn(LocalDate.of(2026, 6, 1));
        request.setConsiderationRupees(9_000_000);
        request.setStampDutyValueRupees(9_500_000.0);
        return request;
    }

    private static List<String> brokenFields(PropertySaleRequest request) {
        return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }
}
