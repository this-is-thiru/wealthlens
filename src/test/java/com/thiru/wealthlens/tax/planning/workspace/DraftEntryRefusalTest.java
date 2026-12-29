package com.thiru.wealthlens.tax.planning.workspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryRefusal.Reason;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Why a draft did not take an entry (W-864 to W-866): the reason, the field and the days that fit, for TY 2026-27. */
class DraftEntryRefusalTest {

    private static final TaxYearId TY_2026 = TaxYearId.of(2026);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String JOB = """
            {"id": "e1", "components": [{"code": {"value": "%s"}, "annualAmount": {"amountInRupees": %s}}],
             "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
             "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}""";

    /** Takes a draft with one job, {@code e1}, and the employer years given, as a save does. */
    private static void take(String job, String employerYears) {
        ObjectNode draft = (ObjectNode) DraftInputsMapper.tree(DraftInputsMapper.blank());
        ((ObjectNode) draft.get("entered")).set("employments", JSON.readTree("[" + job + "]"));
        draft.set("employerYears", JSON.readTree("[" + employerYears + "]"));
        DraftEntryIds.requireNamed(draft);
        DraftInputs bound = DraftInputsMapper.requireBinds(draft);
        EmployerYear.requireFit(bound.employerYears(), bound.entered(), DraftEntryIds.idsOf(draft), TY_2026);
    }

    private static Object refusal(String employerYears) {
        return RefusalFacts.of(() -> take(JOB.formatted("BASIC", "700000"), employerYears));
    }

    private static Object ofDays(Reason reason, String at, LocalDate first, LocalDate last) {
        return new DraftEntryRefusal(reason, at, Optional.ofNullable(first), Optional.ofNullable(last), Optional.empty(), Optional.empty());
    }

    private static Object linkRefusal(String document) {
        JsonNode tree = JSON.readTree(document);
        return RefusalFacts.of(() -> DraftEntryIds.requireNamed(tree));
    }

    @Test
    void requireBinds_whenAnEntryIsNotTaken_saysWhyAndWhere() {
        // When / Then — a misspelt field, a word for a day and for an amount, and a pay code in small letters
        assertThat(refusal("{\"employmentId\": \"e1\", \"joined\": \"2026-09-01\"}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.FIELD_NOT_KNOWN, "/employerYears/0/joined"));
        assertThat(refusal("{\"employmentId\": \"e1\", \"joinedOn\": \"soon\"}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.VALUE_NOT_READ, "/employerYears/0/joinedOn"));
        assertThat(RefusalFacts.of(() -> take(JOB.formatted("BASIC", "\"lots\""), "")))
                .isEqualTo(DraftEntryRefusal.at(Reason.VALUE_NOT_READ, "/entered/employments/0/components/0/annualAmount/amountInRupees"));
        assertThat(RefusalFacts.of(() -> take(JOB.formatted("basic", "700000"), "")))
                .isEqualTo(DraftEntryRefusal.at(Reason.ENTRY_BREAKS_A_RULE, "/entered/employments/0/components/0/code"));
    }

    @Test
    void requireBinds_whenAPayslipsTaxIsBelowNil_keepsItsOwnReasonAndSaysNoAmount() {
        // Given
        String year = "{\"employmentId\": \"e1\", \"payslips\": [{\"paidOn\": \"2026-09-30\", \"taxDeducted\": {\"amountInRupees\": -500}}]}";

        // When / Then
        assertThatThrownBy(() -> take(JOB.formatted("BASIC", "700000"), year))
                .hasMessage("The draft's inputs do not fit at /employerYears/0/payslips/0");
        assertThat(refusal(year)).isEqualTo(DraftEntryRefusal.at(Reason.NEGATIVE, "/employerYears/0/payslips/0/taxDeducted"));
    }

    /** The days are read off the calendar: the year is 1-4-2026 to 31-3-2027, narrowed by the day joined and the day left. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
            "perquisiteValueCovered": {"amountInRupees": -1} | NEGATIVE | /perquisiteValueCovered | |
            "joinedOn": "2026-10-01", "leftOn": "2026-09-30" | LEFT_BEFORE_JOINED | /leftOn | |
            "payslips": [{"taxDeducted": {"amountInRupees": 1}}] | VALUE_MISSING | /payslips/0/paidOn | |
            "payslips": [{"paidOn": "2026-09-30"}] | VALUE_MISSING | /payslips/0/taxDeducted | |
            "changes": [{"code": {"value": "BASIC"}, "annualAmountBefore": {"amountInRupees": 1}}] | VALUE_MISSING | /changes/0/knownOn | |
            "changes": [{"knownOn": "2026-09-30", "annualAmountBefore": {"amountInRupees": 1}}] | VALUE_MISSING | /changes/0/code | |
            "changes": [{"knownOn": "2026-09-30", "code": {"value": "BASIC"}}] | VALUE_MISSING | /changes/0/annualAmountBefore | |
            "changes": [{"knownOn": "2026-09-30", "code": {"value": "BASIC"}, "annualAmountBefore": {"amountInRupees": -1}}] | NEGATIVE | /changes/0/annualAmountBefore | |
            "changes": [{"knownOn": "2026-09-30", "code": {"value": "BONUS"}, "annualAmountBefore": {"amountInRupees": 1}}] | NOT_ENTERED | /changes/0/code | |
            "changes": [{"knownOn": "2027-04-01", "code": {"value": "BASIC"}, "annualAmountBefore": {"amountInRupees": 1}}] | DAY_OUTSIDE_TAX_YEAR | /changes/0/knownOn | 2026-04-01 | 2027-03-31
            "particulars": [{"kinds": ["OTHER_HEAD_INCOME"]}] | VALUE_MISSING | /particulars/0/furnishedOn | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": []}] | VALUE_MISSING | /particulars/0/kinds | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": ["TAX_DEDUCTED"], "taxDeducted": {"amountInRupees": -1}}] | NEGATIVE | /particulars/0/taxDeducted | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": ["TAX_COLLECTED"], "taxCollected": {"amountInRupees": -1}}] | NEGATIVE | /particulars/0/taxCollected | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": ["TAX_DEDUCTED"]}] | CREDIT_DOES_NOT_MATCH_ITS_KIND | /particulars/0/taxDeducted | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": ["OTHER_EMPLOYER_SALARY"]}] | NO_OTHER_EMPLOYMENT | /particulars/0/kinds | |
            "particulars": [{"furnishedOn": "2026-08-01", "kinds": ["OTHER_HEAD_INCOME"]}, {"furnishedOn": "2026-08-01", "kinds": ["OTHER_HEAD_INCOME"]}] | DAY_NOT_AFTER_THE_LAST | /particulars/1/furnishedOn | 2026-08-02 | 2027-03-31
            "joinedOn": "2026-09-01", "particulars": [{"furnishedOn": "2026-08-31", "kinds": ["OTHER_HEAD_INCOME"]}] | DAY_OUTSIDE_EMPLOYMENT | /particulars/0/furnishedOn | 2026-09-01 | 2027-03-31
            "joinedOn": "2026-03-31" | DAY_OUTSIDE_TAX_YEAR | /joinedOn | 2026-04-01 | 2027-03-31
            "leftOn": "2027-04-01" | DAY_OUTSIDE_TAX_YEAR | /leftOn | 2026-04-01 | 2027-03-31
            "sharesFirstSoldOn": "2026-03-31" | DAY_OUTSIDE_TAX_YEAR | /sharesFirstSoldOn | 2026-04-01 |
            "joinedOn": "2026-09-01", "proofsDueBy": "2026-08-31" | DAY_OUTSIDE_EMPLOYMENT | /proofsDueBy | 2026-09-01 | 2027-03-31
            "joinedOn": "2026-09-01", "payslips": [{"paidOn": "2026-08-31", "taxDeducted": {"amountInRupees": 1}}] | DAY_OUTSIDE_EMPLOYMENT | /payslips/0/paidOn | 2026-09-01 | 2027-03-31
            "leftOn": "2026-06-15", "payslips": [{"paidOn": "2026-07-31", "taxDeducted": {"amountInRupees": 1}}] | DAY_OUTSIDE_EMPLOYMENT | /payslips/0/paidOn | 2026-04-01 | 2026-06-15
            "joinedOn": "2026-09-01", "payslips": [{"paidOn": "2027-04-30", "taxDeducted": {"amountInRupees": 1}}] | DAY_OUTSIDE_TAX_YEAR | /payslips/0/paidOn | 2026-09-01 | 2027-03-31
            "payslips": [{"paidOn": "2026-09-01", "taxDeducted": {"amountInRupees": 1}}, {"paidOn": "2026-09-30", "taxDeducted": {"amountInRupees": 1}}] | PAYSLIP_NOT_IN_A_LATER_MONTH | /payslips/1/paidOn | 2026-10-01 | 2027-03-31
            "payslips": [{"paidOn": "2027-03-01", "taxDeducted": {"amountInRupees": 1}}, {"paidOn": "2027-03-31", "taxDeducted": {"amountInRupees": 1}}] | PAYSLIP_NOT_IN_A_LATER_MONTH | /payslips/1/paidOn | |
            """)
    void requireFit_whenAJobsYearDoesNotFit_saysWhyWhereAndTheDaysThatDo(String fields, Reason reason, String at, LocalDate first,
            LocalDate last) {
        // When / Then
        assertThat(refusal("{\"employmentId\": \"e1\", " + fields + "}")).isEqualTo(ofDays(reason, "/employerYears/0" + at, first, last));
    }

    @Test
    void requireFit_whenTwoYearsNameOneJob_saysSoOfTheSecond() {
        // When / Then
        assertThat(refusal("{\"employmentId\": \"e1\"}, {\"employmentId\": \"e1\"}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.EMPLOYMENT_NAMED_TWICE, "/employerYears/1/employmentId"));
    }

    @Test
    void requireNamed_whenALinkOrAnIdDoesNotFit_saysWhyAndWhere() {
        // When / Then
        assertThat(refusal("{\"employmentId\": \"gone\"}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.NOT_ENTERED, "/employerYears/0/employmentId"));
        assertThat(refusal("{}")).isEqualTo(DraftEntryRefusal.at(Reason.VALUE_MISSING, "/employerYears/0/employmentId"));
        assertThat(linkRefusal("{\"entered\": {\"employments\": [{\"id\": \"e1\"}]}, \"employerYears\": [{\"employment\": 0}]}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.NAMED_BY_PLACE, "/employerYears/0/employment"));
        assertThat(linkRefusal("{\"entered\": {\"tenancies\": [{\"id\": \" \"}]}}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.VALUE_MISSING, "/entered/tenancies/0/id"));
        assertThat(linkRefusal("{\"entered\": {\"tenancies\": [{\"id\": \"t\"}, {\"id\": \"t\"}]}}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.ID_REPEATED, "/entered/tenancies/1/id"));
        assertThat(linkRefusal("{\"entered\": {\"houseProperties\": [{\"id\": \"h\", \"name\": \" \"}]}}"))
                .isEqualTo(DraftEntryRefusal.at(Reason.NAME_NOT_SHORT_TEXT, "/entered/houseProperties/0/name"));
    }

    @Test
    void requireFits_whenALinkNamesALandlordOrLenderTheDraftDoesNot_saysWhichLink() {
        // Given
        DraftInputs.ThirdParties landlord = new DraftInputs.ThirdParties(List.of("L1"), List.of(),
                List.of(new DraftInputs.ThirdParties.TenancyLandlord("t0", "L2")), List.of());
        DraftInputs.ThirdParties lender = new DraftInputs.ThirdParties(List.of(), List.of("B1"), List.of(),
                List.of(new DraftInputs.ThirdParties.LoanLender("h0", "l0", "B2")));

        // When / Then
        assertThat(RefusalFacts.of(landlord::requireFits))
                .isEqualTo(DraftEntryRefusal.at(Reason.NOT_ENTERED, "/thirdParties/tenancyLandlords/0/landlordId"));
        assertThat(RefusalFacts.of(lender::requireFits))
                .isEqualTo(DraftEntryRefusal.at(Reason.NOT_ENTERED, "/thirdParties/loanLenders/0/lenderId"));
    }

    @Test
    void ofAmount_whenAnAmountIsBeyondWhatFits_keepsItOutOfTheSentence() {
        // When / Then
        assertThatThrownBy(() -> EvidenceHeld.requireWithin("/evidence/x", Money.of("500"), Money.of("400"), "what is entered"))
                .hasMessage("/evidence/x must be from nil to what is entered");
    }
}
