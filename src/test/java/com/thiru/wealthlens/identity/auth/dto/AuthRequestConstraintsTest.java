package com.thiru.wealthlens.identity.auth.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The sign-in, registration and password-change bodies refuse a missing field at the boundary, naming it (W-380a, W-380c). */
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
        // Given — the notice version is the service's to check against the current notice
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("someone@test.com");
        request.setPassword("password123-long");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of(), broken);
    }

    @Test
    void validate_whenAPasswordChangeLacksBothPasswords_namesBoth() {
        // Given — W-380c
        PasswordChangeRequest request = new PasswordChangeRequest(" ", null);

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("newPassword", "password"), broken);
    }

    @Test
    void validate_whenARegistrationPasswordIsFourteenCharacters_namesIt() {
        // Given — W-380f: 15 is the least for a sole factor (NIST SP 800-63B, Sec. 3.1.1.2 item 1)
        RegistrationRequest request = new RegistrationRequest();
        request.setEmail("someone@test.com");
        request.setPassword("fourteen-chars");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("password"), broken);
    }

    @Test
    void validate_whenANewPasswordIsFourteenCharacters_namesItAndNotTheCurrentOne() {
        // Given — the current password is checked against the stored hash, never against the rule (W-380f Q4a)
        PasswordChangeRequest request = new PasswordChangeRequest("short", "fourteen-chars");

        // When
        List<String> broken = brokenFields(request);

        // Then
        assertEquals(List.of("newPassword"), broken);
    }

    private static List<String> brokenFields(Object request) {
        return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }
}
