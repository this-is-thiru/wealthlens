package com.thiru.wealthlens.taxplanning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.EnteredFacts;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class PositionalLinksTest {

    private static final String THREE_EMPLOYMENTS = """
            {"entered": {"employments": [{"n": "A"}, {"n": "B"}, {"n": "C"}],
                         "gifts": [{"employment": 1, "amount": 1}, {"employment": 2, "amount": 2}],
                         "houseProperties": [{"loans": [{"n": "L0"}, {"n": "L1"}]}, {"loans": [{"n": "M0"}, {"n": "M1"}]}]},
             "employerYears": [{"employment": 2}],
             "thirdParties": {"tenancyLandlords": [], "loanLenders": [{"house": 0, "loan": 1, "lenderId": "x"},
                                                                     {"house": 1, "loan": 1, "lenderId": "y"}]}}""";

    @Test
    void carry_whenAnEarlierEmploymentIsRemoved_movesEveryLaterLinkWithItsEmployment() {
        // Given — the gifts name B (1) and C (2), the employer year C (2); A (0) is removed
        JsonNode document = tree(THREE_EMPLOYMENTS);

        // When
        PositionalLinks.Carried carried = PositionalLinks.carry(document, tree("""
                [{"op": "remove", "path": "/entered/employments/0"}]"""));

        // Then — B is now 0 and C 1, and the links follow them
        assertThat(carried.document().at("/entered/gifts/0/employment").asInt()).isEqualTo(0);
        assertThat(carried.document().at("/entered/gifts/1/employment").asInt()).isEqualTo(1);
        assertThat(carried.document().at("/employerYears/0/employment").asInt()).isEqualTo(1);
        assertThat(JsonPatchApplier.apply(document, carried.patch())).isEqualTo(carried.document());
    }

    @Test
    void carry_whenARemovedEmploymentIsStillNamed_refusesNamingTheLink() {
        // When / Then — gift 0 names B (1)
        assertThatThrownBy(() -> PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "remove", "path": "/entered/employments/1"}]""")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/entered/gifts/0/employment names employment 1, which this patch removes; remove or re-point the link"
                        + " first, in the same patch");
    }

    @Test
    void carry_whenTheLinkIsRemovedFirstInTheSamePatch_removesTheEmployment() {
        // When — gift 0 (B's) goes, then B
        PositionalLinks.Carried carried = PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "remove", "path": "/entered/gifts/0"}, {"op": "remove", "path": "/entered/employments/1"}]"""));

        // Then — C's gift and year now name 1
        assertThat(carried.document().at("/entered/gifts/0/employment").asInt()).isEqualTo(1);
        assertThat(carried.document().at("/employerYears/0/employment").asInt()).isEqualTo(1);
    }

    @Test
    void carry_whenAnEmploymentIsInsertedAtTheStart_movesEveryLinkUp() {
        // When
        PositionalLinks.Carried carried = PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "add", "path": "/entered/employments/0", "value": {"n": "Z"}}]"""));

        // Then
        assertThat(carried.document().at("/entered/gifts/0/employment").asInt()).isEqualTo(2);
        assertThat(carried.document().at("/employerYears/0/employment").asInt()).isEqualTo(3);
    }

    @Test
    void carry_whenAnEmploymentIsAppended_movesNothing() {
        // When — at the end by "-" and by its index
        PositionalLinks.Carried carried = PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "add", "path": "/entered/employments/-", "value": {"n": "D"}},
                 {"op": "add", "path": "/entered/employments/4", "value": {"n": "E"}}]"""));

        // Then — the patch is stored as sent
        assertThat(carried.document().at("/entered/gifts/0/employment").asInt()).isEqualTo(1);
        assertThat(carried.patch().size()).isEqualTo(2);
    }

    @Test
    void carry_whenAnEarlierLoanOfOneHouseIsRemoved_movesOnlyThatHousesLoanLinks() {
        // When
        PositionalLinks.Carried carried = PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "remove", "path": "/entered/houseProperties/1/loans/0"}]"""));

        // Then — house 1's loan 1 is now 0; house 0's stays 1
        assertThat(carried.document().at("/thirdParties/loanLenders/0/loan").asInt()).isEqualTo(1);
        assertThat(carried.document().at("/thirdParties/loanLenders/1/loan").asInt()).isEqualTo(0);
    }

    @Test
    void carry_whenAHouseIsInsertedOrANamedOneRemoved_movesOrRefusesItsLoanLinks() {
        // When
        PositionalLinks.Carried carried = PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "add", "path": "/entered/houseProperties/0", "value": {"loans": []}}]"""));

        // Then
        assertThat(carried.document().at("/thirdParties/loanLenders/0/house").asInt()).isEqualTo(1);
        assertThat(carried.document().at("/thirdParties/loanLenders/1/house").asInt()).isEqualTo(2);
        assertThatThrownBy(() -> PositionalLinks.carry(tree(THREE_EMPLOYMENTS), tree("""
                [{"op": "remove", "path": "/entered/houseProperties/0"}]""")))
                .hasMessageStartingWith("/thirdParties/loanLenders/0/house names house property 0, which this patch removes");
    }

    @Test
    void carry_whenATenancyIsRemoved_movesItsLandlordLinks() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{}, {}]}, "thirdParties": {"tenancyLandlords": [{"tenancy": 1, "landlordId": "l"}]}}""");

        // When
        PositionalLinks.Carried carried = PositionalLinks.carry(document, tree("""
                [{"op": "remove", "path": "/entered/tenancies/0"}]"""));

        // Then
        assertThat(carried.document().at("/thirdParties/tenancyLandlords/0/tenancy").asInt()).isEqualTo(0);
        assertThat(carried.patch().get(1).toString()).isEqualTo(
                "{\"op\":\"replace\",\"path\":\"/thirdParties/tenancyLandlords/0/tenancy\",\"value\":0}");
    }

    @Test
    void employmentLinkedKinds_whenEveryEnteredKindIsRead_holdsEachThatNamesAnEmployment() {
        // Given — each list or optional of entered facts whose record names an employment by position
        List<String> naming = Arrays.stream(EnteredFacts.class.getRecordComponents())
                .filter(component -> namesAnEmployment(elementOf(component)))
                .map(RecordComponent::getName)
                .toList();

        // Then — a kind left out would be silently moved by a removal
        assertThat(PositionalLinks.EMPLOYMENT_LINKED_KINDS).containsExactlyInAnyOrderElementsOf(naming);
    }

    private static Optional<Class<?>> elementOf(RecordComponent component) {
        Type type = component.getGenericType();
        boolean wrapped = component.getType() == List.class || component.getType() == Optional.class;
        if (wrapped && type instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
            return Optional.of(element);
        }
        return Optional.empty();
    }

    private static boolean namesAnEmployment(Optional<Class<?>> element) {
        return element.filter(Class::isRecord).stream()
                .flatMap(type -> Arrays.stream(type.getRecordComponents()))
                .anyMatch(component -> "employment".equals(component.getName()) && component.getType() == int.class);
    }

    private static JsonNode tree(String json) {
        return DraftInputsMapper.MAPPER.readTree(json);
    }
}
