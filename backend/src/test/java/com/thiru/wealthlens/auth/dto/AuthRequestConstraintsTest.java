package com.thiru.wealthlens.auth.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The sign-in and registration bodies refuse a missing email or password at the boundary, naming it (W-380a). */
@Tag("unit")
class AuthRequestConstraintsTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void validate_whenLoginEmailBlankAndPasswordMissing_namesBoth() {
        // Given
        LoginRequest request = new LoginRequest();
        request.setEmail(" ");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("email", "password"), broken);
    }

    @Test
    void validate_whenLoginComplete_breaksNothing() {
        // Given
        LoginRequest request = new LoginRequest();
        request.setEmail("someone@test.com");
        request.setPassword("password123");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of(), broken);
    }

    @Test
    void validate_whenRegistrationEmailBlankAndPasswordMissing_namesBoth() {
        // Given
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("");
        request.setPrivacyNoticeVersion("1");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("email", "password"), broken);
    }

    @Test
    void validate_whenRegistrationHasEmailAndPassword_breaksNothing() {
        // Given — newPassword and privacyNoticeVersion each belong to one of the two routes sharing this type (W-380 (4))
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("someone@test.com");
        request.setPassword("password123");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of(), broken);
    }

    private static List<String> brokenFields(Object request) {
        return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }
}
