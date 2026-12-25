package com.thiru.wealthlens.identity.privacy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The privacy routes' request types refuse a missing field at the boundary, naming it (W-388f). */
@Tag("unit")
class PrivacyRequestConstraintsTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 1, 9, 0);
    private static final BreachText TEXT = new BreachText("description", "consequences", "mitigation", "safety measures");

    @Test
    void validate_whenAGrievanceHasNoText_namesIt() {
        // When / Then
        assertEquals(List.of("text"), brokenFields(new GrievanceStatement(null)));
        assertEquals(List.of("text"), brokenFields(new GrievanceStatement(" ")));
    }

    @Test
    void validate_whenABreachNoticeIsEmpty_namesTheText_theTimeAndTheScope() {
        // When / Then -- the emails depend on the scope, so the service keeps that check
        assertEquals(List.of("becameAwareAt", "scope", "text"), brokenFields(new BreachNoticeRequest(null, null, null, null)));
    }

    @Test
    void validate_whenTheBreachTextIsBlank_namesEachPart() {
        // Given
        BreachNoticeRequest request = new BreachNoticeRequest(new BreachText(null, " ", "", null), AT, BreachScope.LISTED, List.of());

        // When / Then
        assertEquals(List.of("text.consequences", "text.description", "text.mitigation", "text.safetyMeasures"), brokenFields(request));
    }

    @Test
    void validate_whenNoUserEmailedIsNamed_namesTheEmails() {
        // When / Then
        assertEquals(List.of("emails"), brokenFields(new BreachEmails(null)));
    }

    @Test
    void validate_whenABoardExtensionIsEmpty_namesTheDueTimeAndTheReference() {
        // When / Then
        assertEquals(List.of("reference", "reportDueAt"), brokenFields(new BoardExtension(null, " ")));
    }

    @Test
    void validate_whenAReapplicationHasNoSnapshotTime_namesIt() {
        // When / Then
        assertEquals(List.of("snapshotTakenAt"), brokenFields(new ErasureReapplication(null)));
    }

    @Test
    void validate_whenEveryFieldIsGiven_breaksNothing() {
        // When / Then
        assertEquals(List.of(), brokenFields(new GrievanceStatement("My statement was wrong")));
        assertEquals(List.of(), brokenFields(new BreachNoticeRequest(TEXT, AT, BreachScope.EVERY_REGISTERED_USER, null)));
        assertEquals(List.of(), brokenFields(new BreachEmails(List.of("user@example.com"))));
        assertEquals(List.of(), brokenFields(new BoardExtension(AT, "DPB/2026/17")));
        assertEquals(List.of(), brokenFields(new ErasureReapplication(AT)));
    }

    private static List<String> brokenFields(Object request) {
        return VALIDATOR.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }
}
