package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class FamilyLinksTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A draft stored before W-503: every kind of family link, each by position. */
    private static JsonNode positional() {
        return JSON.readTree("""
                {"entered": {
                  "healthPayments": [{"familyMembers": [1, 0]}],
                  "disabledDependantSupport": [{"familyMember": 1}],
                  "specifiedDiseaseTreatment": [{"familyMember": null}, {"familyMember": 0}],
                  "leaveTravel": [{"travellers": [{"familyMember": null}, {"familyMember": 1}]}]}}""");
    }

    @Test
    void named_whenLinksAreStoredByPosition_namesEachByTheIdOfTheMemberAtIt() {
        // When — the family added Asha first, then Bala
        JsonNode named = FamilyLinks.named(positional(), List.of("asha", "bala"));

        // Then
        assertThat(named.at("/entered/healthPayments/0/familyMembers").toString()).isEqualTo("[\"bala\",\"asha\"]");
        assertThat(named.at("/entered/disabledDependantSupport/0/familyMember").asString()).isEqualTo("bala");
        assertThat(named.at("/entered/specifiedDiseaseTreatment/0/familyMember").isNull()).isTrue();
        assertThat(named.at("/entered/specifiedDiseaseTreatment/1/familyMember").asString()).isEqualTo("asha");
        assertThat(named.at("/entered/leaveTravel/0/travellers/0/familyMember").isNull()).isTrue();
        assertThat(named.at("/entered/leaveTravel/0/travellers/1/familyMember").asString()).isEqualTo("bala");
    }

    @Test
    void named_whenAPositionIsPastTheFamily_leavesItForTheSaveToRefuse() {
        // When — one member only, so position 1 names nobody
        JsonNode named = FamilyLinks.named(positional(), List.of("asha"));

        // Then
        assertThat(named.at("/entered/disabledDependantSupport/0/familyMember").asInt()).isEqualTo(1);
        assertThatThrownBy(() -> FamilyLinks.requireNamed(named, Set.of("asha"), "p1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("/entered/healthPayments/0/familyMembers/0 names a family member by position; send the member's id"
                        + " from GET /api/v1/me/tax/profiles/p1/family-members");
        assertThat(RefusalFacts.of(() -> FamilyLinks.requireNamed(named, Set.of("asha"), "p1")))
                .isEqualTo(DraftEntryRefusal.at(DraftEntryRefusal.Reason.NAMED_BY_PLACE, "/entered/healthPayments/0/familyMembers/0"));
    }

    @Test
    void requireNamed_whenEveryLinkIsAMemberOfTheFamily_passes() {
        // Given
        JsonNode named = FamilyLinks.named(positional(), List.of("asha", "bala"));

        // When / Then
        FamilyLinks.requireNamed(named, Set.of("asha", "bala"), "p1");
    }

    @Test
    void requireNamed_whenALinkNamesAnIdOutsideTheFamily_refusesNamingIt() {
        // Given
        JsonNode named = FamilyLinks.named(positional(), List.of("asha", "bala"));

        // When / Then
        assertThatThrownBy(() -> FamilyLinks.requireNamed(named, Set.of("asha"), "p1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("/entered/healthPayments/0/familyMembers/0 names family member bala, which is not in the profile's family");
        assertThat(RefusalFacts.of(() -> FamilyLinks.requireNamed(named, Set.of("asha"), "p1")))
                .isEqualTo(DraftEntryRefusal.at(DraftEntryRefusal.Reason.NOT_IN_PROFILE, "/entered/healthPayments/0/familyMembers/0"));
    }
}
