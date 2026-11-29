package com.thiru.wealthlens.taxengine.rules.condition;

import static com.thiru.wealthlens.taxengine.rules.RuleRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.id.ComponentCode;
import com.thiru.wealthlens.taxengine.rules.id.DeclarationCode;
import com.thiru.wealthlens.taxengine.rules.id.ItemFactId;
import com.thiru.wealthlens.taxengine.rules.id.NodeId;
import com.thiru.wealthlens.taxengine.rules.id.RuleId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * One positive and one negative case per predicate, plus the two behaviours the algebra's usefulness
 * rests on: a missing fact throws rather than denying, and a failing condition can say why.
 *
 * <p>W-021b and W-021c extend this class with the amount, structure and composition predicates.
 */
class ConditionTest {

    private static final ItemFactId VEHICLE_ENGINE = new ItemFactId("vehicle.engine");
    private static final ItemFactId ENGINE_CC = new ItemFactId("vehicle.engine.cc");
    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");
    private static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");
    private static final ItemFactId MATURES_ON = new ItemFactId("capitalgains.matures.on");

    private static ConditionContext resident(int age) {
        return ConditionContext.residentIndividualAged(age);
    }

    private static ConditionContext nonResident(int age) {
        return new ConditionContext(
                ResidentialStatus.NON_RESIDENT, PersonType.INDIVIDUAL, Map.of(AgeSubject.SELF, age), Map.of());
    }

    @Nested
    @DisplayName("IsResident")
    class Residency {

        @Test
        void holds_whenResident() {
            assertThat(new IsResident().holds(resident(35))).isTrue();
        }

        @Test
        void doesNotHold_whenNotResident() {
            // RATE-SLAB-AGE-001: the higher old-regime exemptions are for residents only
            assertThat(new IsResident().holds(nonResident(65))).isFalse();
        }

        @Test
        void describe_readsAsAReasonAClaimWasRefused() {
            assertThat(new IsResident().describe()).isEqualTo("the assessee is resident");
        }
    }

    @Nested
    @DisplayName("AgeAtLeast — the subject matters")
    class Age {

        @Test
        void holds_atExactlyTheThreshold() {
            // "60 or over" includes 60
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).holds(resident(60))).isTrue();
        }

        @Test
        void doesNotHold_oneYearBelow() {
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).holds(resident(59))).isFalse();
        }

        @Test
        void selfAndInsuredPersonAreDifferentQuestions() {
            // Given — DED-80D-007: the taxpayer is 45, the insured parent is 70
            ConditionContext ctx = new ConditionContext(
                    ResidentialStatus.RESIDENT,
                    PersonType.INDIVIDUAL,
                    Map.of(AgeSubject.SELF, 45, AgeSubject.INSURED_PERSON, 70),
                    Map.of());

            // Then — without the subject field these two would be the same predicate,
            // and the rule would collapse to a test of the taxpayer's own age
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).holds(ctx)).isFalse();
            assertThat(new AgeAtLeast(60, AgeSubject.INSURED_PERSON).holds(ctx)).isTrue();
        }

        @Test
        void holds_whenTheSubjectsAgeWasNeverSupplied_throwsRatherThanDenying() {
            // D-NOSILENT: a denial that looks like a legitimate result is worse than an error
            assertThatThrownBy(() -> new AgeAtLeast(60, AgeSubject.INSURED_PERSON).holds(resident(70)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("INSURED_PERSON");
        }

        @Test
        void describe_namesTheSubject() {
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).describe()).isEqualTo("you are 60 or over");
            assertThat(new AgeAtLeast(60, AgeSubject.INSURED_PERSON).describe())
                    .isEqualTo("the insured person is 60 or over");
        }

        @Test
        void construction_rejectsANegativeThresholdAndAMissingSubject() {
            assertThatThrownBy(() -> new AgeAtLeast(-1, AgeSubject.SELF))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new AgeAtLeast(60, null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("whose age");
        }
    }

    @Nested
    @DisplayName("HasPersonType")
    class Kind {

        @Test
        void holds_forTheDeclaredType() {
            assertThat(new HasPersonType(Set.of(PersonType.INDIVIDUAL)).holds(resident(35))).isTrue();
        }

        @Test
        void construction_whenTheSetIsEmpty_isRejected() {
            // A rule that applies to nobody is a pack mistake, not a rule
            assertThatThrownBy(() -> new HasPersonType(Set.of()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("applies to nobody");
        }
    }

    @Nested
    @DisplayName("IsCertifiedDisabled — a minimum, not an equality")
    class Disability {

        private static ConditionContext certified(DisabilitySeverity severity) {
            return new ConditionContext(
                    ResidentialStatus.RESIDENT,
                    PersonType.INDIVIDUAL,
                    Map.of(AgeSubject.SELF, 40),
                    Map.of(AgeSubject.SELF, severity));
        }

        @Test
        void holds_atTheSameSeverity() {
            assertThat(new IsCertifiedDisabled(DisabilitySeverity.DISABILITY)
                            .holds(certified(DisabilitySeverity.DISABILITY)))
                    .isTrue();
        }

        @Test
        void holds_whenCertifiedMoreSeverely() {
            // DED-80U-001's ₹1,25,000 rung does not stop the ₹75,000 rung's condition being met
            assertThat(new IsCertifiedDisabled(DisabilitySeverity.DISABILITY)
                            .holds(certified(DisabilitySeverity.SEVERE_DISABILITY)))
                    .isTrue();
        }

        @Test
        void doesNotHold_whenCertifiedLessSeverely() {
            assertThat(new IsCertifiedDisabled(DisabilitySeverity.SEVERE_DISABILITY)
                            .holds(certified(DisabilitySeverity.DISABILITY)))
                    .isFalse();
        }

        @Test
        void doesNotHold_whenNoCertificateWasRecorded() {
            // s.154(2) requires the certificate with the return, so its absence IS the answer —
            // unlike a missing age, which is a gap in what the taxpayer told us
            assertThat(new IsCertifiedDisabled(DisabilitySeverity.DISABILITY).holds(resident(40)))
                    .isFalse();
        }
    }

    @Nested
    @DisplayName("ConditionContext")
    class Context {

        @Test
        void maps_areDefensivelyCopied() {
            Map<AgeSubject, Integer> mutable = new java.util.HashMap<>();
            mutable.put(AgeSubject.SELF, 60);
            ConditionContext ctx =
                    new ConditionContext(ResidentialStatus.RESIDENT, PersonType.INDIVIDUAL, mutable, Map.of());

            mutable.put(AgeSubject.SELF, 20);

            assertThat(ctx.age(AgeSubject.SELF)).isEqualTo(60);
        }

        @Test
        void construction_whenPersonTypeIsMissing_isRejected() {
            assertThatThrownBy(() -> new ConditionContext(ResidentialStatus.RESIDENT, null, Map.of(), Map.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ---------------------------------------------------------------- W-021b

    private static final NodeId TOTAL_INCOME = new NodeId("total.income");
    private static final ComponentCode HRA = new ComponentCode("HRA");
    private static final DeclarationCode SYNTHETIC_YES_NO = new DeclarationCode("SYNTHETIC_YES_NO");
    private static final DeclarationCode SYNTHETIC_AMOUNT = new DeclarationCode("SYNTHETIC_AMOUNT");

    /** A context carrying computation facts as well as person facts. */
    private static ConditionContext claim(
            Map<NodeId, Money> values,
            Set<HeadCode> heads,
            Set<ComponentCode> components,
            Set<EvidenceType> evidence) {
        return new ConditionContext(
                ResidentialStatus.RESIDENT,
                PersonType.INDIVIDUAL,
                Map.of(AgeSubject.SELF, 40),
                Map.of(),
                values,
                heads,
                components,
                evidence,
                ItemFacts.NONE, Declarations.NONE, Optional.empty(), ReturnFacts.NONE);
    }

    private static ConditionContext withIncome(String totalIncome) {
        return claim(
                Map.of(TOTAL_INCOME, Money.of(totalIncome)),
                Set.of(), Set.of(), Set.of());
    }

    @Nested
    @DisplayName("IncomeAtMost and IncomeAtLeast — inclusive at the boundary")
    class Amounts {

        @Test
        void incomeAtMost_holdsExactlyAtTheLimit() {
            // The rebate applies where income "does not exceed" the threshold — 12,00,000 qualifies
            assertThat(new IncomeAtMost(TOTAL_INCOME, Money.of("1200000")).holds(withIncome("1200000")))
                    .isTrue();
        }

        @Test
        void incomeAtMost_doesNotHoldOneRupeeAbove() {
            assertThat(new IncomeAtMost(TOTAL_INCOME, Money.of("1200000")).holds(withIncome("1200001")))
                    .isFalse();
        }

        @Test
        void incomeAtLeast_holdsExactlyAtTheThreshold() {
            assertThat(new IncomeAtLeast(TOTAL_INCOME, Money.of("5000000")).holds(withIncome("5000000")))
                    .isTrue();
        }

        @Test
        void incomeAtLeast_doesNotHoldOneRupeeBelow() {
            assertThat(new IncomeAtLeast(TOTAL_INCOME, Money.of("5000000")).holds(withIncome("4999999")))
                    .isFalse();
        }

        @Test
        void holds_whenTheNodeWasNeverComputed_throws() {
            // A threshold compared against a value nobody produced is a pipeline ordering bug,
            // not a taxpayer who earns zero
            assertThatThrownBy(() ->
                            new IncomeAtMost(new NodeId("never.computed"), Money.ZERO)
                                    .holds(withIncome("100")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("never.computed");
        }
    }

    @Nested
    @DisplayName("HasIncomeUnderHead — the s.202(4)(a) trap")
    class Heads {

        @Test
        void holds_whenTheHeadIsPresent() {
            ConditionContext ctx = claim(
                    Map.of(),
                    Set.of(HeadCode.SALARIES, HeadCode.BUSINESS_OR_PROFESSION),
                    Set.of(), Set.of());

            assertThat(new HasIncomeUnderHead(HeadCode.BUSINESS_OR_PROFESSION).holds(ctx)).isTrue();
        }

        @Test
        void doesNotHold_forASalariedTaxpayerWithNoBusinessIncome() {
            // REG-OPTOUT-YEARLY-001: this is exactly why a salaried person may switch every year
            ConditionContext ctx =
                    claim(Map.of(), Set.of(HeadCode.SALARIES), Set.of(), Set.of());

            assertThat(new HasIncomeUnderHead(HeadCode.BUSINESS_OR_PROFESSION).holds(ctx)).isFalse();
        }

        @Test
        void presenceIsTestedNotAmount() {
            // F32's trap: ₹50,000 of freelance work is not a small amount of business income
            // for this purpose. It is business income, and the lock-in attaches.
            ConditionContext ctx = claim(
                    Map.of(TOTAL_INCOME, Money.of("50000")),
                    Set.of(HeadCode.BUSINESS_OR_PROFESSION),
                    Set.of(), Set.of());

            assertThat(new HasIncomeUnderHead(HeadCode.BUSINESS_OR_PROFESSION).holds(ctx)).isTrue();
        }
    }

    @Nested
    @DisplayName("ComponentPresent")
    class Components {

        @Test
        void holdsOnPresenceRegardlessOfAmount() {
            ConditionContext ctx =
                    claim(Map.of(), Set.of(), Set.of(HRA), Set.of());

            assertThat(new ComponentPresent(HRA).holds(ctx)).isTrue();
            assertThat(new ComponentPresent(new ComponentCode("LTA")).holds(ctx)).isFalse();
        }
    }

    @Nested
    @DisplayName("EvidenceRecorded — absence is an answer, not a gap")
    class Evidence {

        @Test
        void holds_whenTheArtefactWasFurnished() {
            ConditionContext ctx = claim(
                    Map.of(), Set.of(), Set.of(),
                    Set.of(EvidenceType.INSTITUTION_REPORT_80G));

            assertThat(new EvidenceRecorded(EvidenceType.INSTITUTION_REPORT_80G).holds(ctx)).isTrue();
        }

        @Test
        void doesNotHold_whenNothingWasFurnished() {
            // s.133(6): an 80G claim is allowed on the institution's report, not on a receipt —
            // so "no report" is the answer, not missing information
            ConditionContext ctx =
                    claim(Map.of(), Set.of(), Set.of(), Set.of());

            assertThat(new EvidenceRecorded(EvidenceType.INSTITUTION_REPORT_80G).holds(ctx)).isFalse();
        }

        @Test
        void aReceiptForOneClaimIsNotEvidenceForAnother() {
            ConditionContext ctx = claim(
                    Map.of(), Set.of(), Set.of(),
                    Set.of(EvidenceType.LANDLORD_PAN));

            assertThat(new EvidenceRecorded(EvidenceType.LENDER_PAN).holds(ctx)).isFalse();
        }
    }

    // ---------------------------------------------------------------- W-021c

    @Nested
    @DisplayName("AllOf, AnyOf, Not")
    class Composition {

        @Test
        void anyOf_isTheShapeDED80D007IsIn() {
            // 15-review-findings.md:533 — either the taxpayer or the insured person is 60 or over.
            // Taxpayer 45, insured parent 70.
            ConditionContext ctx = new ConditionContext(
                    ResidentialStatus.RESIDENT,
                    PersonType.INDIVIDUAL,
                    Map.of(AgeSubject.SELF, 45, AgeSubject.INSURED_PERSON, 70),
                    Map.of());

            Condition rule = AnyOf.of(
                    new AgeAtLeast(60, AgeSubject.SELF),
                    new AgeAtLeast(60, AgeSubject.INSURED_PERSON));

            assertThat(rule.holds(ctx)).isTrue();
        }

        @Test
        void anyOf_doesNotHold_whenNoLimbDoes() {
            ConditionContext ctx = new ConditionContext(
                    ResidentialStatus.RESIDENT,
                    PersonType.INDIVIDUAL,
                    Map.of(AgeSubject.SELF, 45, AgeSubject.INSURED_PERSON, 50),
                    Map.of());

            assertThat(AnyOf.of(
                                    new AgeAtLeast(60, AgeSubject.SELF),
                                    new AgeAtLeast(60, AgeSubject.INSURED_PERSON))
                            .holds(ctx))
                    .isFalse();
        }

        @Test
        void allOf_requiresEveryLimb() {
            ConditionContext ctx = resident(65);

            assertThat(AllOf.of(new IsResident(), new AgeAtLeast(60, AgeSubject.SELF)).holds(ctx))
                    .isTrue();
            assertThat(AllOf.of(new IsResident(), new AgeAtLeast(80, AgeSubject.SELF)).holds(ctx))
                    .isFalse();
        }

        @Test
        void not_negatesTheAnswer() {
            assertThat(new Not(new IsResident()).holds(nonResident(40))).isTrue();
            assertThat(new Not(new IsResident()).holds(resident(40))).isFalse();
        }

        @Test
        void nesting_composesToArbitraryDepth() {
            // resident AND (60+ OR certified disabled) — the shape DED-80U-001 needs
            ConditionContext ctx = new ConditionContext(
                    ResidentialStatus.RESIDENT,
                    PersonType.INDIVIDUAL,
                    Map.of(AgeSubject.SELF, 45),
                    Map.of(AgeSubject.SELF, DisabilitySeverity.SEVERE_DISABILITY));

            Condition rule = AllOf.of(
                    new IsResident(),
                    AnyOf.of(
                            new AgeAtLeast(60, AgeSubject.SELF),
                            new IsCertifiedDisabled(DisabilitySeverity.DISABILITY)));

            assertThat(rule.holds(ctx)).isTrue();
            assertThat(new Not(rule).holds(ctx)).isFalse();
        }
    }

    @Nested
    @DisplayName("short-circuiting — a settled condition does not demand more facts")
    class ShortCircuit {

        /** Taxpayer is 65; the insured person's age was never supplied. */
        private static ConditionContext taxpayerSixtyFiveOnly() {
            return ConditionContext.residentIndividualAged(65);
        }

        @Test
        void anyOf_stopsAtTheFirstLimbThatHolds() {
            // Evaluating every limb would throw for INSURED_PERSON, blocking a valid claim to
            // collect a fact that cannot change the outcome
            Condition rule = AnyOf.of(
                    new AgeAtLeast(60, AgeSubject.SELF),
                    new AgeAtLeast(60, AgeSubject.INSURED_PERSON));

            assertThat(rule.holds(taxpayerSixtyFiveOnly())).isTrue();
        }

        @Test
        void anyOf_withTheLimbsReversed_throwsOnTheMissingFact() {
            // The honest cost of short-circuiting: with facts missing, order decides.
            // Rules should list their cheapest and most certain limbs first.
            Condition rule = AnyOf.of(
                    new AgeAtLeast(60, AgeSubject.INSURED_PERSON),
                    new AgeAtLeast(60, AgeSubject.SELF));

            assertThatThrownBy(() -> rule.holds(taxpayerSixtyFiveOnly()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("INSURED_PERSON");
        }

        @Test
        void allOf_stopsAtTheFirstLimbThatFails() {
            Condition rule = AllOf.of(
                    new IsResident(), new AgeAtLeast(60, AgeSubject.INSURED_PERSON));

            // Not resident, so the missing insured-person age is never asked for
            assertThat(rule.holds(nonResident(65))).isFalse();
        }

        @Test
        void not_propagatesTheFailureRatherThanInvertingIt() {
            // Turning a missing fact into true would allow a deduction because nobody knew
            assertThatThrownBy(() ->
                            new Not(new AgeAtLeast(60, AgeSubject.INSURED_PERSON))
                                    .holds(taxpayerSixtyFiveOnly()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("explaining a refusal")
    class Explanation {

        @Test
        void allOf_namesTheLimbThatFailed() {
            AllOf rule = AllOf.of(new IsResident(), new AgeAtLeast(60, AgeSubject.SELF));

            assertThat(rule.firstFailing(nonResident(65)))
                    .get()
                    .extracting(Condition::describe)
                    .isEqualTo("the assessee is resident");
        }

        @Test
        void describe_readsAsProse() {
            assertThat(AllOf.of(new IsResident(), new AgeAtLeast(60, AgeSubject.SELF)).describe())
                    .isEqualTo("the assessee is resident and you are 60 or over");
            assertThat(new Not(new IsResident()).describe())
                    .isEqualTo("not (the assessee is resident)");
        }
    }

    @Nested
    @DisplayName("empty composites are rejected")
    class EmptyComposites {

        @Test
        void allOf_empty_wouldAllowEveryTaxpayer() {
            assertThatThrownBy(() -> new AllOf(java.util.List.of()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("allow every taxpayer");
        }

        @Test
        void anyOf_empty_wouldDenyEveryTaxpayer() {
            assertThatThrownBy(() -> new AnyOf(java.util.List.of()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("deny every taxpayer");
        }

        @Test
        void not_requiresACondition() {
            assertThatThrownBy(() -> new Not(null)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("ItemFactIs")
    class ItemFact {

        private ConditionContext aboutCar(String engine) {
            return resident(40).about(ItemFacts.of(VEHICLE_ENGINE, engine));
        }

        @Test
        void holds_whenTheItemHasTheCode_isTrue() {
            // Given
            Condition small = new ItemFactIs(VEHICLE_ENGINE, "UP_TO_1600_CC");

            // When / Then
            assertThat(small.holds(aboutCar("UP_TO_1600_CC"))).isTrue();
        }

        @Test
        void holds_whenTheItemHasAnotherCode_isFalse() {
            // Given
            Condition small = new ItemFactIs(VEHICLE_ENGINE, "UP_TO_1600_CC");

            // When / Then
            assertThat(small.holds(aboutCar("ABOVE_1600_CC"))).isFalse();
        }

        @Test
        void holds_whenTheItemLacksTheFact_throwsRatherThanChoosingAnotherRow() {
            // Given
            Condition small = new ItemFactIs(VEHICLE_ENGINE, "UP_TO_1600_CC");

            // When / Then
            assertThatThrownBy(() -> small.holds(resident(40)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("vehicle.engine");
        }

        @Test
        void construct_whenCodeBlank_isRefused() {
            assertThatThrownBy(() -> new ItemFactIs(VEHICLE_ENGINE, " "))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("ItemFactAtMost")
    class ItemQuantity {

        // Table II's lower column: "does not exceed 1.6 litres" — 1600 cc (DR 01 PERQ-CAR-2026)
        private final Condition upTo1600 = new ItemFactAtMost(ENGINE_CC, 1600);

        private ConditionContext aboutCapacity(long cc) {
            return resident(40).about(new ItemFacts(Map.of(), Map.of(ENGINE_CC, cc), Map.of()));
        }

        @Test
        void holds_whenTheQuantityIsTheLimit_isTrue() {
            assertThat(upTo1600.holds(aboutCapacity(1600))).isTrue();
        }

        @Test
        void holds_whenTheQuantityIsOneAboveTheLimit_isFalse() {
            assertThat(upTo1600.holds(aboutCapacity(1601))).isFalse();
        }

        @Test
        void holds_whenTheItemLacksTheQuantity_throwsRatherThanChoosingAnotherRow() {
            assertThatThrownBy(() -> upTo1600.holds(resident(40)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("vehicle.engine.cc");
        }
    }

    @Nested
    @DisplayName("ItemDateBefore")
    class ItemDate {

        // S.O. 5054(E) clause (I): "before the 1st day of October, 2004" (egazette 2018/190360 p.3)
        private final Condition beforeOctober2004 = new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2004, 10, 1));

        private ConditionContext acquiredOn(LocalDate date) {
            return resident(40).about(new ItemFacts(Map.of(), Map.of(), Map.of(ACQUIRED_ON, date)));
        }

        @Test
        void holds_whenTheDateIsTheDayBefore_isTrue() {
            assertThat(beforeOctober2004.holds(acquiredOn(LocalDate.of(2004, 9, 30)))).isTrue();
        }

        @Test
        void holds_whenTheDateIsTheDayItself_isFalse() {
            // "before" is strict: 1-10-2004 is clause (II)
            assertThat(beforeOctober2004.holds(acquiredOn(LocalDate.of(2004, 10, 1)))).isFalse();
        }

        @Test
        void holds_whenTheItemLacksTheDate_throwsRatherThanChoosingAnotherRow() {
            assertThatThrownBy(() -> beforeOctober2004.holds(resident(40)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("capitalgains.acquired.on");
        }
    }

    @Nested
    @DisplayName("ItemDateOnOrAfter")
    class ItemDatesCompared {

        // FA 2026 s.43 (2025 s.70(1)(x)): "held ... till maturity" — a redemption on the maturity date is at maturity
        private final Condition tillMaturity = new ItemDateOnOrAfter(TRANSFERRED_ON, MATURES_ON);

        private ConditionContext redeemedOn(LocalDate transferredOn) {
            return resident(40).about(new ItemFacts(Map.of(), Map.of(),
                    Map.of(TRANSFERRED_ON, transferredOn, MATURES_ON, LocalDate.of(2026, 6, 1))));
        }

        @Test
        void holds_whenTheDateIsTheOtherDateItself_isTrue() {
            assertThat(tillMaturity.holds(redeemedOn(LocalDate.of(2026, 6, 1)))).isTrue();
        }

        @Test
        void holds_whenTheDateIsTheDayAfter_isTrue() {
            assertThat(tillMaturity.holds(redeemedOn(LocalDate.of(2026, 6, 2)))).isTrue();
        }

        @Test
        void holds_whenTheDateIsTheDayBefore_isFalse() {
            assertThat(tillMaturity.holds(redeemedOn(LocalDate.of(2026, 5, 31)))).isFalse();
        }

        @Test
        void holds_whenTheItemLacksTheOtherDate_throwsNamingIt() {
            ConditionContext noMaturity = resident(40).about(new ItemFacts(Map.of(), Map.of(),
                    Map.of(TRANSFERRED_ON, LocalDate.of(2026, 6, 1))));
            assertThatThrownBy(() -> tillMaturity.holds(noMaturity))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("capitalgains.matures.on");
        }
    }

    @Nested
    @DisplayName("isAboutItem")
    class AboutItem {

        @Test
        void isAboutItem_whenAnItemPredicate_isTrue() {
            // Then
            assertThat(new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC").isAboutItem()).isTrue();
            assertThat(new ItemFactAtMost(ENGINE_CC, 1600).isAboutItem()).isTrue();
            assertThat(new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2004, 10, 1)).isAboutItem()).isTrue();
        }

        @Test
        void isAboutItem_whenOnlyAboutThePerson_isFalse() {
            // Then
            assertThat(new IsResident().isAboutItem()).isFalse();
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).isAboutItem()).isFalse();
            assertThat(AnyOf.of(new IsResident(), new HasPersonType(Set.of(PersonType.HUF))).isAboutItem()).isFalse();
        }

        @Test
        void isAboutItem_whenACompositionHasAnItemLimb_isTrue() {
            // Then — a mixed limb is about the item: tested with the item, the person's facts are there too
            assertThat(AllOf.of(new IsResident(), new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC")).isAboutItem()).isTrue();
            assertThat(new Not(new ItemFactAtMost(ENGINE_CC, 1600)).isAboutItem()).isTrue();
        }
    }

    @Nested
    @DisplayName("itemFactsRead")
    class ItemFactsRead {

        @Test
        void itemFactsRead_whenAnItemPredicate_isItsFact() {
            // Then
            assertThat(new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC").itemFactsRead()).containsExactly(VEHICLE_ENGINE);
            assertThat(new ItemFactAtMost(ENGINE_CC, 1600).itemFactsRead()).containsExactly(ENGINE_CC);
            assertThat(new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2004, 10, 1)).itemFactsRead())
                    .containsExactly(ACQUIRED_ON);
        }

        @Test
        void itemFactsRead_whenOnlyAboutThePerson_isEmpty() {
            // Then
            assertThat(new IsResident().itemFactsRead()).isEmpty();
            assertThat(new AgeAtLeast(60, AgeSubject.SELF).itemFactsRead()).isEmpty();
        }

        @Test
        void itemFactsRead_whenAComposition_isEveryLimbsFacts() {
            // Then — a person limb adds nothing; the item limbs through any depth
            assertThat(AllOf.of(new IsResident(), new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC"),
                    new ItemFactAtMost(ENGINE_CC, 1600)).itemFactsRead())
                    .containsExactlyInAnyOrder(VEHICLE_ENGINE, ENGINE_CC);
            assertThat(AnyOf.of(new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC"),
                    new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2004, 10, 1))).itemFactsRead())
                    .containsExactlyInAnyOrder(VEHICLE_ENGINE, ACQUIRED_ON);
            assertThat(new Not(AllOf.of(new ItemFactAtMost(ENGINE_CC, 1600))).itemFactsRead())
                    .containsExactly(ENGINE_CC);
        }
    }

    @Nested
    @DisplayName("the algebra is closed")
    class SealedFamily {

        /** One instance of each permitted predicate. */
        private static java.util.List<Condition> oneOfEach() {
            return java.util.List.of(
                    new IsResident(),
                    new IsOrdinarilyResident(),
                    new HousePropertiesOwnedAtMost(2),
                    new HasLossUnderHead(HeadCode.HOUSE_PROPERTY),
                    new HasLossBroughtForward(HeadCode.HOUSE_PROPERTY),
                    new HasLossCarriedForward(HeadCode.CAPITAL_GAINS),
                    new CapitalGainsOnlyInParts(Set.of(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY"))),
                    new CapitalGainsPartAtMost(new CapitalGainsPart("LONG_TERM_LISTED_EQUITY"), Money.ZERO),
                    new DeductionAllowedUnder(Set.of(new RuleId("OS-BANKER-COMMISSION"))),
                    new AgeAtLeast(60, AgeSubject.SELF),
                    new HasPersonType(Set.of(PersonType.INDIVIDUAL)),
                    new IsCertifiedDisabled(DisabilitySeverity.DISABILITY),
                    new IncomeAtMost(TOTAL_INCOME, Money.ZERO),
                    new IncomeAtLeast(TOTAL_INCOME, Money.ZERO),
                    new HasIncomeUnderHead(HeadCode.SALARIES),
                    new ComponentPresent(HRA),
                    new EvidenceRecorded(EvidenceType.LANDLORD_PAN),
                    new ItemFactIs(VEHICLE_ENGINE, "ELECTRIC"),
                    new ItemFactAtMost(ENGINE_CC, 1600),
                    new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2004, 10, 1)),
                    new ItemDateOnOrAfter(TRANSFERRED_ON, MATURES_ON),
                    new Declared(SYNTHETIC_YES_NO),
                    new DeclaredAmountAbove(SYNTHETIC_AMOUNT, Money.of("1000")),
                    AllOf.of(new IsResident()),
                    AnyOf.of(new IsResident()),
                    new Not(new IsResident()));
        }

        /**
         * An exhaustive switch with no {@code default} over all twenty-six predicates. This does not
         * merely pass — it <b>compiles</b>, and that is the assertion. A twenty-seventh {@code Condition}
         * breaks this line, which is the whole reason the interface is sealed.
         *
         * <p>{@code EffectiveBetween} is deliberately absent: withdrawn by 18-temporal-versioning
         * V-2, because a rule whose limit changes mid-year keeps one rule id — the id is the
         * contract — and the change is a second RuleVersion, not a date-guarded twin.
         */
        @Test
        void everyConditionIsAccountedFor() {
            java.util.List<Condition> all = oneOfEach();
            Class<?>[] permitted = Condition.class.getPermittedSubclasses();

            assertThat(all.stream().map(Object::getClass).toList())
                    .containsExactlyInAnyOrder(permitted);

            // Part E's list, after the W-021 erratum: 12, not the 16 the backlog claimed (PaidOtherThanInCash removed,
            // W-197); the three item facts; the two declarations (W-090a1); r.164(2)'s two person facts (W-090c1a); and the
            // four facts of a computed return (W-090c1b1); its two losses across years (W-090c1b2); two of an item's dates
            // compared (W-437b)
            assertThat(all).hasSize(26);
        }
    }

    /** One of each permitted {@link Condition}: whether it reads the item, and which item facts (W-240c). */
    static Stream<Arguments> everyKindOfCondition() {
        Condition engineIs = new ItemFactIs(VEHICLE_ENGINE, "PETROL");
        Condition engineAtMost = new ItemFactAtMost(ENGINE_CC, 1600);
        Condition aged = new AgeAtLeast(60, AgeSubject.SELF);
        return Stream.of(
                Arguments.of(engineIs, true, Set.of(VEHICLE_ENGINE)),
                Arguments.of(engineAtMost, true, Set.of(ENGINE_CC)),
                Arguments.of(new ItemDateBefore(ACQUIRED_ON, LocalDate.of(2018, 1, 31)), true, Set.of(ACQUIRED_ON)),
                Arguments.of(new ItemDateOnOrAfter(TRANSFERRED_ON, MATURES_ON), true, Set.of(TRANSFERRED_ON, MATURES_ON)),
                Arguments.of(new IsResident(), false, Set.of()),
                Arguments.of(aged, false, Set.of()),
                Arguments.of(new HasPersonType(Set.of(PersonType.INDIVIDUAL)), false, Set.of()),
                Arguments.of(new IsCertifiedDisabled(DisabilitySeverity.DISABILITY), false, Set.of()),
                Arguments.of(new IncomeAtMost(TOTAL_INCOME, Money.of("500000")), false, Set.of()),
                Arguments.of(new IncomeAtLeast(TOTAL_INCOME, Money.of("500000")), false, Set.of()),
                Arguments.of(new HasIncomeUnderHead(HeadCode.SALARIES), false, Set.of()),
                Arguments.of(new ComponentPresent(HRA), false, Set.of()),
                Arguments.of(new EvidenceRecorded(EvidenceType.LANDLORD_PAN), false, Set.of()),
                Arguments.of(new Declared(SYNTHETIC_YES_NO), false, Set.of()),
                Arguments.of(new DeclaredAmountAbove(SYNTHETIC_AMOUNT, Money.of("1000")), false, Set.of()),
                Arguments.of(new AllOf(List.of(new IsResident(), engineIs)), true, Set.of(VEHICLE_ENGINE)),
                Arguments.of(new AnyOf(List.of(aged, new IsResident())), false, Set.of()),
                Arguments.of(new Not(engineAtMost), true, Set.of(ENGINE_CC)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyKindOfCondition")
    void isAboutItem_whenEachKindOfCondition_isTrueExactlyWhereAnItemFactIsRead(Condition condition, boolean aboutItem,
            Set<ItemFactId> factsRead) {
        // When / Then
        assertThat(condition.isAboutItem()).isEqualTo(aboutItem);
        assertThat(condition.itemFactsRead()).isEqualTo(factsRead);
    }

    /** Each condition record made bad on its own (W-240c). */
    static Stream<Arguments> refusals() {
        return Stream.of(
                refusal("AnyOf null", () -> new AnyOf(null), "AnyOf must have at least one limb"),
                refusal("AnyOf empty", () -> new AnyOf(List.of()), "AnyOf must have at least one limb"),
                refusal("AllOf null", () -> new AllOf(null), "AllOf must have at least one limb"),
                refusal("AllOf empty", () -> new AllOf(List.of()), "AllOf must have at least one limb"),
                refusal("ItemDateBefore fact null", () -> new ItemDateBefore(null, LocalDate.of(2018, 1, 31)),
                        "ItemDateBefore needs a fact and a date"),
                refusal("ItemDateBefore date null", () -> new ItemDateBefore(ACQUIRED_ON, null),
                        "ItemDateBefore needs a fact and a date"),
                refusal("ItemDateOnOrAfter fact null", () -> new ItemDateOnOrAfter(null, MATURES_ON),
                        "ItemDateOnOrAfter needs two dated facts"),
                refusal("ItemDateOnOrAfter other null", () -> new ItemDateOnOrAfter(TRANSFERRED_ON, null),
                        "ItemDateOnOrAfter needs two dated facts"),
                refusal("ItemFactIs fact null", () -> new ItemFactIs(null, "PETROL"), "ItemFactIs needs a fact and a code"),
                refusal("ItemFactIs code null", () -> new ItemFactIs(VEHICLE_ENGINE, null),
                        "ItemFactIs needs a fact and a code"),
                refusal("ItemFactIs code blank", () -> new ItemFactIs(VEHICLE_ENGINE, " "),
                        "ItemFactIs needs a fact and a code"),
                refusal("ItemFactAtMost fact null", () -> new ItemFactAtMost(null, 1600), "ItemFactAtMost needs a fact"),
                refusal("IncomeAtLeast node null", () -> new IncomeAtLeast(null, Money.ZERO),
                        "IncomeAtLeast needs both a node and a threshold"),
                refusal("IncomeAtLeast threshold null", () -> new IncomeAtLeast(TOTAL_INCOME, null),
                        "IncomeAtLeast needs both a node and a threshold"),
                refusal("IncomeAtMost node null", () -> new IncomeAtMost(null, Money.ZERO),
                        "IncomeAtMost needs both a node and a limit"),
                refusal("IncomeAtMost limit null", () -> new IncomeAtMost(TOTAL_INCOME, null),
                        "IncomeAtMost needs both a node and a limit"),
                refusal("HasPersonType null", () -> new HasPersonType(null), "HasPersonType must name at least one type"),
                refusal("HasPersonType empty", () -> new HasPersonType(Set.of()),
                        "HasPersonType must name at least one type"),
                refusal("ItemFacts codes null", () -> new ItemFacts(null, Map.of(), Map.of()),
                        "ItemFacts needs its codes, quantities and dates"),
                refusal("ItemFacts quantities null", () -> new ItemFacts(Map.of(), null, Map.of()),
                        "ItemFacts needs its codes, quantities and dates"),
                refusal("ItemFacts dates null", () -> new ItemFacts(Map.of(), Map.of(), null),
                        "ItemFacts needs its codes, quantities and dates"),
                refusal("HasIncomeUnderHead null", () -> new HasIncomeUnderHead(null), "HasIncomeUnderHead must name a head"),
                refusal("EvidenceRecorded null", () -> new EvidenceRecorded(null),
                        "EvidenceRecorded must name an evidence type"),
                refusal("ComponentPresent null", () -> new ComponentPresent(null), "ComponentPresent must name a component"),
                refusal("IsCertifiedDisabled null", () -> new IsCertifiedDisabled(null),
                        "IsCertifiedDisabled must state a minimum severity"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    void construct_whenOneFieldIsBad_isRefusedNamingIt(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }

    @Test
    void describe_whenOneOrSeveralPersonTypes_namesTheOneOrListsThem() {
        // When / Then — HasPersonType.java:30
        assertThat(new HasPersonType(Set.of(PersonType.INDIVIDUAL)).describe()).isEqualTo("the assessee is INDIVIDUAL");
        assertThat(new HasPersonType(Set.of(PersonType.INDIVIDUAL, PersonType.HUF)).describe())
                .startsWith("the assessee is one of [");
    }

    @Test
    void describe_whenTheMinimumIsSevereOrNot_namesTheCertificate() {
        // When / Then — IsCertifiedDisabled.java:34
        assertThat(new IsCertifiedDisabled(DisabilitySeverity.SEVERE_DISABILITY).describe())
                .isEqualTo("a certificate of severe disability has been furnished");
        assertThat(new IsCertifiedDisabled(DisabilitySeverity.DISABILITY).describe())
                .isEqualTo("a certificate of disability has been furnished");
    }

    @Test
    void firstFailing_whenTheFirstLimbHoldsAndTheSecondFails_isTheSecond() {
        // Given — resident, aged 30: residence holds, sixty years does not
        Condition sixty = new AgeAtLeast(60, AgeSubject.SELF);
        AllOf both = new AllOf(List.of(new IsResident(), sixty));

        // When / Then
        assertThat(both.firstFailing(resident(30))).contains(sixty);
    }
}
