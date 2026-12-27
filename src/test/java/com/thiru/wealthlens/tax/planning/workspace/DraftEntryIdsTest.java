package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** The ids a stored draft gives its tenancies, house properties and loans, and the links that name them (W-504a). */
class DraftEntryIdsTest {

    @Test
    void named_whenADraftWasStoredWithoutIds_givesEachEntryOneAndNamesItsLinksById() {
        // Given — a draft stored before W-504a: a tenancy, a house with a loan, both links by position
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"rentPaid": 1}],
                             "houseProperties": [{"loans": [{"interestPayable": 1}]}]},
                 "thirdParties": {"tenancyLandlords": [{"tenancy": 0, "landlordId": "L1"}],
                                  "loanLenders": [{"house": 0, "loan": 0, "lenderId": "B1"}]}}""");

        // When
        JsonNode named = DraftEntryIds.named(document);

        // Then — each entry carries a stable id, and each link names it
        assertThat(named.at("/entered/tenancies/0/id").asString()).isEqualTo("tenancy-0");
        assertThat(named.at("/entered/houseProperties/0/id").asString()).isEqualTo("house-0");
        assertThat(named.at("/entered/houseProperties/0/loans/0/id").asString()).isEqualTo("loan-0-0");
        assertThat(named.at("/thirdParties/tenancyLandlords/0/tenancyId").asString()).isEqualTo("tenancy-0");
        assertThat(named.at("/thirdParties/tenancyLandlords/0/tenancy").isMissingNode()).isTrue();
        assertThat(named.at("/thirdParties/loanLenders/0/houseId").asString()).isEqualTo("house-0");
        assertThat(named.at("/thirdParties/loanLenders/0/loanId").asString()).isEqualTo("loan-0-0");
        assertThat(named.at("/thirdParties/loanLenders/0/house").isMissingNode()).isTrue();
    }

    @Test
    void named_whenAPositionIsPastTheEntries_leavesItForTheSaveToRefuse() {
        // Given — one tenancy, a link to position 3
        JsonNode document = tree("""
                {"entered": {"tenancies": [{}]},
                 "thirdParties": {"tenancyLandlords": [{"tenancy": 3, "landlordId": "L1"}]}}""");

        // When
        JsonNode named = DraftEntryIds.named(document);

        // Then — the link keeps its position, so the save refuses it
        assertThat(named.at("/thirdParties/tenancyLandlords/0/tenancy").asInt()).isEqualTo(3);
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(named))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/thirdParties/tenancyLandlords/0/tenancy names an entry by position; send the id the draft"
                        + " gave it");
    }

    @Test
    void assign_whenAnEntryHasNoId_givesItOneAndKeepsTheIdsAlreadyStored() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "tenancy-0"}, {}]}}""");

        // When
        DraftEntryIds.assign(document);

        // Then — the stored id stays; the new entry gets one
        assertThat(document.at("/entered/tenancies/0/id").asString()).isEqualTo("tenancy-0");
        assertThat(document.at("/entered/tenancies/1/id").asString()).isNotBlank();
    }

    @Test
    void requireNamed_whenTwoEntriesShareAnId_refusesNamingTheSecond() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "same"}, {"id": "same"}]}}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/entered/tenancies/1/id same is also the id of an earlier entry");
    }

    @Test
    void requireNamed_whenAnIdIsBlank_refusesNamingIt() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "  "}]}}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/entered/tenancies/0/id must not be blank");
    }

    @Test
    void requireNamed_whenALinkNamesATenancyTheDraftDoesNotHold_refusesNamingIt() {
        // Given — a link naming a tenancy the entries do not hold
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "t0"}]},
                 "thirdParties": {"tenancyLandlords": [{"tenancyId": "gone", "landlordId": "L1"}]}}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/thirdParties/tenancyLandlords/0/tenancyId gone is not one of /entered/tenancies");
    }

    @Test
    void requireNamed_whenALinkNamesALoanTheDraftDoesNotHold_refusesNamingIt() {
        // Given — a loan link naming a loan of the house the entries do not hold
        JsonNode document = tree("""
                {"entered": {"houseProperties": [{"id": "h0", "loans": [{"id": "l0"}]}]},
                 "thirdParties": {"loanLenders": [{"houseId": "h0", "loanId": "gone", "lenderId": "B1"}]}}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/thirdParties/loanLenders/0/loanId gone is not one of /entered/houseProperties/h0/loans");
    }

    @Test
    void named_whenEntriesWithIdsAreReordered_leavesTheirLinksNamingTheSameEntries() {
        // Given — a draft already carrying ids, its link naming the second tenancy
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "t0"}, {"id": "t1"}]},
                 "thirdParties": {"tenancyLandlords": [{"tenancyId": "t1", "landlordId": "L1"}]}}""");

        // When — the list is replaced in the other order
        ((ObjectNode) document.get("entered")).set("tenancies", tree("[{\"id\": \"t1\"}, {\"id\": \"t0\"}]"));

        // Then — the link is untouched, still naming t1
        assertThat(DraftEntryIds.named(document).at("/thirdParties/tenancyLandlords/0/tenancyId").asString()).isEqualTo("t1");
    }

    @Test
    void withoutIds_whenTheDocumentCarriesIds_stripsThemFromACopyAndKeepsTheStoredOne() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "t0"}], "houseProperties": [{"id": "h0", "loans": [{"id": "l0"}]}]}}""");

        // When
        JsonNode stripped = DraftEntryIds.withoutIds(document);

        // Then
        assertThat(stripped.at("/entered/tenancies/0/id").isMissingNode()).isTrue();
        assertThat(stripped.at("/entered/houseProperties/0/id").isMissingNode()).isTrue();
        assertThat(stripped.at("/entered/houseProperties/0/loans/0/id").isMissingNode()).isTrue();
        assertThat(document.at("/entered/tenancies/0/id").asString()).isEqualTo("t0");
    }

    @Test
    void idsOf_whenAHouseIsNamed_readsTheNameAndTheEngineNeverSeesIt() {
        // Given
        JsonNode document = tree("""
                {"entered": {"houseProperties": [{"id": "h0", "name": "Pune flat"}, {"id": "h1"}]}}""");

        // When / Then
        assertThat(DraftEntryIds.idsOf(document).houses()).extracting(DraftEntryIds.EntryIds.House::name)
                .containsExactly(Optional.of("Pune flat"), Optional.empty());
        assertThat(DraftEntryIds.forEngine(document).at("/entered/houseProperties/0/name").isMissingNode()).isTrue();
        assertThat(document.at("/entered/houseProperties/0/name").asString()).isEqualTo("Pune flat");
    }

    @Test
    void requireNamed_whenAHousesNameIsNoShortText_refusesNamingItsPath() {
        // When / Then
        for (String name : List.of("\" \"", "7", "\"" + "a".repeat(101) + "\"")) {
            JsonNode document = tree("{\"entered\": {\"houseProperties\": [{\"id\": \"h0\", \"name\": " + name + "}]}}");
            assertThatThrownBy(() -> DraftEntryIds.requireNamed(document)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("/entered/houseProperties/0/name must be text of 1 to 100 characters, or absent");
        }
    }

    @Test
    void idsOf_whenTheDocumentCarriesIds_readsThemInEntryOrder() {
        // Given
        JsonNode document = tree("""
                {"entered": {"tenancies": [{"id": "t0"}, {"id": "t1"}],
                             "houseProperties": [{"id": "h0", "loans": [{"id": "l0"}, {"id": "l1"}]}]}}""");

        // When
        DraftEntryIds.EntryIds ids = DraftEntryIds.idsOf(document);

        // Then
        assertThat(ids.tenancyIds()).containsExactly("t0", "t1");
        assertThat(ids.houseId(0)).isEqualTo("h0");
        assertThat(ids.loanId(0, 1)).isEqualTo("l1");
    }

    @Test
    void named_whenADraftWasStoredWithoutEmploymentIds_givesEachOneAndNamesItsLinksById() {
        // Given — a draft stored before W-504b: one employment, its employer year and a gift by position
        JsonNode document = tree("""
                {"entered": {"employments": [{"n": "A"}], "gifts": [{"employment": 0, "amount": 1}]},
                 "employerYears": [{"employment": 0}]}""");

        // When
        JsonNode named = DraftEntryIds.named(document);

        // Then
        assertThat(named.at("/entered/employments/0/id").asString()).isEqualTo("employment-0");
        assertThat(named.at("/entered/gifts/0/employmentId").asString()).isEqualTo("employment-0");
        assertThat(named.at("/entered/gifts/0/employment").isMissingNode()).isTrue();
        assertThat(named.at("/employerYears/0/employmentId").asString()).isEqualTo("employment-0");
        assertThat(named.at("/employerYears/0/employment").isMissingNode()).isTrue();
    }

    @Test
    void assign_whenAnEmploymentHasNoId_givesItOne() {
        // Given
        JsonNode document = tree("""
                {"entered": {"employments": [{"id": "employment-0"}, {}]}}""");

        // When
        DraftEntryIds.assign(document);

        // Then
        assertThat(document.at("/entered/employments/0/id").asString()).isEqualTo("employment-0");
        assertThat(document.at("/entered/employments/1/id").asString()).isNotBlank();
    }

    @Test
    void requireNamed_whenALinkNamesAnEmploymentTheDraftDoesNotHold_refusesNamingIt() {
        // Given — a gift naming an employment the entries do not hold
        JsonNode document = tree("""
                {"entered": {"employments": [{"id": "employment-0"}], "gifts": [{"employmentId": "gone", "amount": 1}]}}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/entered/gifts/0/employmentId gone is not one of /entered/employments");
    }

    @Test
    void requireNamed_whenAnEmployerYearNamesAnEmploymentByPosition_refusesNamingIt() {
        // Given
        JsonNode document = tree("""
                {"entered": {"employments": [{"id": "employment-0"}]}, "employerYears": [{"employment": 0}]}""");

        // When / Then
        assertThatThrownBy(() -> DraftEntryIds.requireNamed(document))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("/employerYears/0/employment names an entry by position; send the id the draft gave it");
    }

    @Test
    void forEngine_whenAnEmploymentLinkIsNamedById_translatesItToItsPositionAndStripsTheIds() {
        // Given — two employments, the gift naming the second by id
        JsonNode document = tree("""
                {"entered": {"employments": [{"id": "employment-0"}, {"id": "employment-1"}],
                             "gifts": [{"employmentId": "employment-1", "amount": 1}]},
                 "employerYears": [{"employmentId": "employment-1"}]}""");

        // When
        JsonNode bound = DraftEntryIds.forEngine(document);

        // Then — the engine reads a position; the ids are gone; the employer year keeps its id
        assertThat(bound.at("/entered/gifts/0/employment").asInt()).isEqualTo(1);
        assertThat(bound.at("/entered/gifts/0/employmentId").isMissingNode()).isTrue();
        assertThat(bound.at("/entered/employments/0/id").isMissingNode()).isTrue();
        assertThat(bound.at("/employerYears/0/employmentId").asString()).isEqualTo("employment-1");
    }

    @Test
    void employmentLinkedKinds_whenEveryEnteredKindIsRead_holdsEachThatNamesAnEmployment() {
        // Given — each list or optional of entered facts whose record names an employment by position
        List<String> naming = Arrays.stream(EnteredFacts.class.getRecordComponents())
                .filter(component -> namesAnEmployment(elementOf(component)))
                .map(RecordComponent::getName)
                .toList();

        // Then — a kind left out would keep naming its employment by position
        assertThat(DraftEntryIds.EMPLOYMENT_LINKED_KINDS).containsExactlyInAnyOrderElementsOf(naming);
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
