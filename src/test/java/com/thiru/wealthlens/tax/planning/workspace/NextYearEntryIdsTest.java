package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Entries read for the engine, which holds no ids, are named again as the draft names them (W-966). */
class NextYearEntryIdsTest {

    private static final String DOCUMENT = """
            [{"op": "add", "path": "/entered/employments/-", "value": {"id": "first-job", "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 1200000.50}}],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER", "dearnessAllowanceCountsForRetirement": false,
              "companyEmployer": null}},
             {"op": "add", "path": "/entered/employments/-", "value": {"id": "second-job", "components": [],
              "termsIncludeDearnessAllowance": false, "employerKind": "OTHER", "dearnessAllowanceCountsForRetirement": false,
              "companyEmployer": null}},
             {"op": "add", "path": "/entered/houseProperties/-", "value": {"id": "flat", "occupancy": "LET",
              "expectedLettingValue": {"amountInRupees": 300000}, "rentReceivable": {"amountInRupees": 300000},
              "unrealisedRent": {"amountInRupees": 0}, "vacantPartOfYear": false, "localTaxesPaid": {"amountInRupees": 0},
              "ownershipShare": {"fraction": 0.5}, "arrearsReceived": {"amountInRupees": 0}, "acquiredOrConstructedOn": "2026-10-01",
              "loans": [{"id": "bank-loan", "use": "ACQUISITION_OR_CONSTRUCTION", "borrowedOn": "2026-10-01",
                "interestPayable": {"amountInRupees": 100000}, "preConstructionInterest": {"amountInRupees": 0},
                "interestDeductedUnderChapterEight": {"amountInRupees": 0}, "lenderCertificateHeld": true,
                "payableOutsideIndiaUntaxed": false}]}},
             {"op": "add", "path": "/entered/retirementPayments/-", "value": {"employmentId": "second-job",
              "component": {"value": "GRATUITY"}, "entry": "OTHER_GRATUITY", "arrearsReliefAllowed": false,
              "separation": {"serviceBegan": "2010-01-01", "separatedOn": "2026-09-30",
                "monthsBefore": [{"month": "2026-08", "amounts": {"BASIC": {"amountInRupees": 100000}}}]}}}]""";

    @Test
    void tree_whenTheEntriesHadIds_givesThemBackInOrder() {
        // Given
        JsonNode stored = DraftInputsMapper.tree(DraftInputsMapper.blank());
        JsonNode document = JsonPatchApplier.apply(stored, DraftInputsMapper.MAPPER.readTree(DOCUMENT));
        EnteredFacts entered = DraftInputsMapper.bind(document).entered();

        // When
        JsonNode again = DraftInputsMapper.tree(entered, DraftEntryIds.idsOf(document));

        // Then
        assertThat(DraftEntryIds.idsOf(again).employmentIds()).isEqualTo(List.of("first-job", "second-job"));
        assertThat(again.at("/entered/houseProperties/0/id").asString()).isEqualTo("flat");
        assertThat(again.at("/entered/houseProperties/0/loans/0/id").asString()).isEqualTo("bank-loan");
        assertThat(again.at("/entered/retirementPayments/0/employmentId").asString()).isEqualTo("second-job");
        assertThat(DraftInputsMapper.requireBinds(again).entered()).isEqualTo(entered);
    }
}
