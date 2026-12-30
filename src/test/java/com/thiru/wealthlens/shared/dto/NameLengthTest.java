package com.thiru.wealthlens.shared.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRequest;
import com.thiru.wealthlens.tax.planning.compute.DraftFirstFigureRequest;
import com.thiru.wealthlens.tax.planning.profile.EmployerRequest;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRequest;
import com.thiru.wealthlens.tax.planning.profile.LandlordRequest;
import com.thiru.wealthlens.tax.planning.profile.LenderRequest;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRequest;
import com.thiru.wealthlens.tax.planning.workspace.DraftLabelRequest;
import com.thiru.wealthlens.tax.planning.workspace.NewDraftRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Every name a person types for someone or something of theirs is at most 200 characters (W-909). */
@Tag("unit")
class NameLengthTest {

    static Stream<Arguments> names() {
        return Stream.of(Arguments.of(AccountHolderRequest.class, "name"), Arguments.of(TaxpayerProfileRequest.class, "name"),
                Arguments.of(FamilyMemberRequest.class, "name"), Arguments.of(EmployerRequest.class, "name"),
                Arguments.of(LandlordRequest.class, "name"), Arguments.of(LenderRequest.class, "name"),
                Arguments.of(NewDraftRequest.class, "label"), Arguments.of(DraftLabelRequest.class, "label"),
                Arguments.of(DraftFirstFigureRequest.class, "label"));
    }

    @ParameterizedTest
    @MethodSource("names")
    void nameLength_whenANameIsPastTwoHundred_refusesItAndTakesTwoHundred(Class<?> request, String field) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            // Given
            Validator validator = factory.getValidator();

            // When / Then
            assertThat(validator.validateValue(request, field, "x".repeat(200))).isEmpty();
            assertThat(validator.validateValue(request, field, "x".repeat(201))).extracting(ConstraintViolation::getMessage)
                    .containsExactly("must be at most 200 characters long");
        }
    }
}
