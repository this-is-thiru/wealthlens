package com.thiru.wealthlens.portfolio.charges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardProblem.Kind;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AggregatorType;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeSide;
import com.thiru.wealthlens.portfolio.charges.dto.enums.DedupeScope;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeFormulaEvaluator;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeSlab;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * What makes a rate card safe to accept.
 *
 * <p>Rate cards are data, so the compiler cannot check them and a mistake survives until a trade is
 * priced — by which time it has been applied to a quarter of transactions. Several behaviours
 * elsewhere in the engine are documented as "the validator prevents this"; this is where that
 * promise is kept.
 *
 * <p>Every case asserts the message. An exception type tells whoever is fixing a seed file nothing
 * about which rule is wrong.
 */
@ExtendWith(MockitoExtension.class)
class ChargeScheduleValidatorTest {

    private static final Set<String> CATALOGUE =
            Set.of("BROKERAGE", "GST", "STT", "DP", "SEBI_FEE", "EXIT_LOAD");

    @Mock
    private ChargeCatalogueRepository chargeCatalogueRepository;

    private ChargeScheduleValidator validator;

    @BeforeEach
    void setUp() {
        when(chargeCatalogueRepository.findByStatus(EntityStatus.ACTIVE))
                .thenReturn(CATALOGUE.stream().map(ChargeScheduleValidatorTest::catalogued).toList());
        validator = new ChargeScheduleValidator(chargeCatalogueRepository, new ChargeFormulaEvaluator());
    }

    @Test
    void validate_whenTheCardIsSound_passes() {
        assertThatCode(() -> validator.validate(schedule(brokerage(), gst()))).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- structure

    @Test
    void validate_whenTheCardHasNoRules_isRejected() {
        // Given — an empty card resolves and then prices everything at zero, which is
        // indistinguishable from a broker that charges nothing
        assertThatThrownBy(() -> validator.validate(schedule()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no rules");
    }

    @Test
    void validate_whenTwoRulesShareACode_isRejected() {
        // Given — a derived rule naming the code would silently pick up both
        ChargeRule duplicate = flat("BROKERAGE", 30.0, 20);

        assertThatThrownBy(() -> validator.validate(schedule(brokerage(), duplicate)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("more than once");
    }

    @Test
    void validate_whenACodeIsNotInTheCatalogue_isRejected() {
        // Given — the catalogue is what stops a typo becoming a charge nobody recognises, and what
        // lets a report label a line
        ChargeRule unknown = flat("BROKERGE", 20.0, 10);

        assertThatThrownBy(() -> validator.validate(schedule(unknown)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERGE")
                .hasMessageContaining("catalogue");
    }

    @Test
    void validate_whenTheEndDatePrecedesTheStartDate_isRejected() {
        ChargeScheduleEntity schedule = schedule(brokerage());
        schedule.setEndDate(LocalDate.of(2025, 3, 1));

        assertThatThrownBy(() -> validator.validate(schedule))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("end date");
    }

    @Test
    void validate_whenThereIsNoStartDate_isRejected() {
        // Given — validity is decided by the date window alone, so a card without one resolves for
        // no trade at all
        ChargeScheduleEntity schedule = schedule(brokerage());
        schedule.setStartDate(null);

        assertThatThrownBy(() -> validator.validate(schedule))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("start date");
    }

    // ---------------------------------------------------------------- basis parameters

    @Test
    void validate_whenATurnoverRuleHasNoRate_isRejected() {
        assertThatThrownBy(() -> validator.validate(schedule(rule("STT", ChargeBasis.TURNOVER, 10))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("STT")
                .hasMessageContaining("rate");
    }

    @Test
    void validate_whenAFlatRuleHasNoAmount_isRejected() {
        assertThatThrownBy(() -> validator.validate(schedule(rule("BROKERAGE", ChargeBasis.FLAT, 10))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("flat amount");
    }

    @Test
    void validate_whenAPerUnitRuleHasNoAmount_isRejected() {
        assertThatThrownBy(() -> validator.validate(schedule(rule("SEBI_FEE", ChargeBasis.PER_UNIT, 10))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("SEBI_FEE")
                .hasMessageContaining("per unit amount");
    }

    @Test
    void validate_whenAScopedFlatRuleHasNoAmount_isRejected() {
        ChargeRule rule = rule("DP", ChargeBasis.SCOPED_FLAT, 10);
        rule.setDedupeScope(DedupeScope.PER_SCRIP_PER_DAY);

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("DP")
                .hasMessageContaining("flat amount");
    }

    @Test
    void validate_whenAFormulaRuleHasNoExpression_isRejected() {
        assertThatThrownBy(() -> validator.validate(schedule(rule("EXIT_LOAD", ChargeBasis.FORMULA, 10))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXIT_LOAD")
                .hasMessageContaining("formula");
    }

    @Test
    void validate_whenARateIsNegative_isRejected() {
        // Given — a charge that pays the user
        ChargeRule rule = rule("STT", ChargeBasis.TURNOVER, 10);
        rule.setRate(-0.1);

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("STT")
                .hasMessageContaining("negative");
    }

    // ---------------------------------------------------------------- aggregator (D7)

    @Test
    void validate_whenARuleHasARateAndAFlatAmountWithoutAnAggregator_isRejected() {
        // Given — D7. The superseded implementation resolved this to zero, silently, so a mispriced
        // card looked exactly like a free trade.
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.TURNOVER, 10);
        rule.setRate(0.03);
        rule.setFlatAmount(20.0);

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("aggregator");
    }

    @Test
    void validate_whenAnAggregatorIsDeclaredWithoutBothOperands_isRejected() {
        // Given — nothing to choose between, so the aggregator states an intent the card does not
        // carry out
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.TURNOVER, 10);
        rule.setRate(0.03);
        rule.setAggregator(AggregatorType.MIN);

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("aggregator");
    }

    @Test
    void validate_whenARateAndAFlatAmountAreAggregated_passes() {
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.TURNOVER, 10);
        rule.setRate(0.03);
        rule.setFlatAmount(20.0);
        rule.setAggregator(AggregatorType.MIN);

        assertThatCode(() -> validator.validate(schedule(rule))).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- derived ordering

    @Test
    void validate_whenADerivedRuleNamesNoCodes_isRejected() {
        ChargeRule gst = derived("GST", 100, List.of());

        assertThatThrownBy(() -> validator.validate(schedule(brokerage(), gst)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("GST")
                .hasMessageContaining("base");
    }

    @Test
    void validate_whenADerivedRuleNamesACodeTheCardDoesNotCarry_isRejected() {
        ChargeRule gst = derived("GST", 100, List.of("BROKERAGE", "DP"));

        assertThatThrownBy(() -> validator.validate(schedule(brokerage(), gst)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("GST")
                .hasMessageContaining("DP");
    }

    @Test
    void validate_whenAStatutoryCardTaxesCodesOnTheBrokersCard_passes() {
        // Given — no broker, so a statutory card (D-381 D1a): its GST taxes BROKERAGE and DP, which
        // live on the broker's card; both are catalogued
        ChargeScheduleEntity statutory = statutory(flat("STT", 100.0, 20), derived("GST", 100, List.of("BROKERAGE", "DP")));

        assertThatCode(() -> validator.validate(statutory)).doesNotThrowAnyException();
    }

    @Test
    void validate_whenAStatutoryCardTaxesACodeNotInTheCatalogue_isRejected() {
        ChargeScheduleEntity statutory = statutory(derived("GST", 100, List.of("BROKERGE")));

        assertThatThrownBy(() -> validator.validate(statutory))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("GST")
                .hasMessageContaining("BROKERGE");
    }

    @Test
    void validate_whenAStatutoryCardNamesAPlan_isRejected() {
        // Given — a plan is a broker's negotiated terms; the law has none
        ChargeScheduleEntity statutory = statutory(flat("STT", 100.0, 20));
        statutory.setPlanCode("PLAN_A");

        assertThatThrownBy(() -> validator.validate(statutory))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("statutory")
                .hasMessageContaining("PLAN_A");
    }

    @Test
    void validate_whenAStatutoryCardRequiresAnInstrumentProfile_isRejected() {
        ChargeScheduleEntity statutory = statutory(flat("STT", 100.0, 20));
        statutory.setRequiresInstrumentProfile(true);

        assertThatThrownBy(() -> validator.validate(statutory))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("statutory")
                .hasMessageContaining("instrument profile");
    }

    @Test
    void validate_whenACardNamesAKindThatTradesUnderAnotherAssetType_isRejected() {
        // Given — an exchange-traded fund trades as EQUITY, so this card would never be chosen (W-651)
        ChargeScheduleEntity statutory = statutory(flat("STT", 100.0, 20));
        statutory.setAssetType(AssetType.MUTUAL_FUND);
        statutory.setInstrumentKind(InstrumentKind.EXCHANGE_TRADED_FUND);

        assertThatThrownBy(() -> validator.validate(statutory))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXCHANGE_TRADED_FUND, which trades as EQUITY, but its asset type is MUTUAL_FUND");
    }

    @Test
    void validate_whenADerivedRuleNamesACodeEvaluatedAfterIt_isRejected() {
        // Given — the accumulator holds only what has already been applied, so this taxes a line
        // that does not exist yet and quietly under-collects
        ChargeRule gst = derived("GST", 5, List.of("BROKERAGE"));

        assertThatThrownBy(() -> validator.validate(schedule(brokerage(), gst)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("GST")
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("order");
    }

    @Test
    void validate_whenADerivedRuleNamesACodeAtItsOwnOrder_isRejected() {
        // Given — equal order is broken by code, which is deterministic but not something a rate
        // card should be made to depend on
        ChargeRule gst = derived("GST", 10, List.of("BROKERAGE"));

        assertThatThrownBy(() -> validator.validate(schedule(brokerage(), gst)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("order");
    }

    // ---------------------------------------------------------------- slabs

    @Test
    void validate_whenASlabRuleHasNoBands_isRejected() {
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of());

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE")
                .hasMessageContaining("band");
    }

    @Test
    void validate_whenSlabBandsOverlap_isRejected() {
        // Given — two bands claim 10000, so which applies would depend on declaration order
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(0.0, 20000.0, 50.0), slab(10000.0, null, 100.0)));

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("overlap");
    }

    @Test
    void validate_whenSlabBandsLeaveAGap_isRejected() {
        // Given — a trade landing in the gap charges nothing, and looks exactly like a trade that
        // genuinely attracts no brokerage
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(0.0, 10000.0, 50.0), slab(20000.0, null, 100.0)));

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("gap");
    }

    @Test
    void validate_whenSlabBandsAreContiguous_passes() {
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(0.0, 10000.0, 50.0), slab(10000.0, null, 100.0)));

        assertThatCode(() -> validator.validate(schedule(rule))).doesNotThrowAnyException();
    }

    @Test
    void validate_whenTheLowestBandStartsAboveTheFloor_isRejected() {
        // Given — W-382b (D-1090): an exit load banded from 30 days leaves a 10-day lot in no band
        ChargeRule rule = rule("EXIT_LOAD", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(30.0, 365.0, 50.0), slab(365.0, null, 0.0)));

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("rule EXIT_LOAD has no band below 30.0");
    }

    @Test
    void validate_whenTheTopBandIsClosed_isRejected() {
        // Given — a lot held 400 days falls in no band
        ChargeRule rule = rule("EXIT_LOAD", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(0.0, 365.0, 50.0)));

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("rule EXIT_LOAD has no band from 365.0 upwards");
    }

    @Test
    void validate_whenOneOpenBandCoversEverything_passes() {
        ChargeRule rule = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        rule.setSlabs(List.of(slab(null, null, 20.0)));

        assertThatCode(() -> validator.validate(schedule(rule))).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- expressions

    @Test
    void validate_whenAFormulaCannotBeParsed_isRejected() {
        ChargeRule rule = rule("EXIT_LOAD", ChargeBasis.FORMULA, 10);
        rule.setFormula("#turnover *");

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXIT_LOAD");
    }

    @Test
    void validate_whenAnEligibilityPredicateCannotBeParsed_isRejected() {
        ChargeRule rule = brokerage();
        rule.setEligibility("#holdingDays <");

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BROKERAGE");
    }

    @Test
    void validate_whenAnExpressionNamesAVariableThatDoesNotExist_isRejected() {
        // Given — ADR-24. A typo parses cleanly, evaluates to null, and silently disables its rule
        // forever. Nothing else can catch this, because rate cards are data.
        ChargeRule rule = brokerage();
        rule.setEligibility("#equityOrientd == true");

        assertThatThrownBy(() -> validator.validate(schedule(rule)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("equityOrientd");
    }

    @Test
    void validate_whenAnExpressionNamesKnownVariables_passes() {
        // Given — the whole documented vocabulary in one card
        ChargeRule rule = rule("EXIT_LOAD", ChargeBasis.FORMULA, 20);
        rule.setFormula("#turnover * 0.01 + #quantity * #price + #lotSize + #charges['BROKERAGE']");
        rule.setEligibility("#holdingDays < 365 and #holdingMonths < 12 and #equityOriented == true and #side == 'SELL'"
                + " and #fundCategory == 'DEBT' and #planType == 'REGULAR' and #premium >= 0");

        assertThatCode(() -> validator.validate(schedule(brokerage(), rule))).doesNotThrowAnyException();
    }

    @Test
    void validate_reportsEveryProblemAtOnce() {
        // Given — fixing a seed file one exception at a time is a poor way to spend an afternoon
        ChargeRule missingRate = rule("STT", ChargeBasis.TURNOVER, 10);
        ChargeRule missingAmount = rule("DP", ChargeBasis.FLAT, 20);

        assertThatThrownBy(() -> validator.validate(schedule(missingRate, missingAmount)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("STT")
                .hasMessageContaining("DP");
    }

    @Test
    void validate_whenAnyAmountIsNegative_isRejected() {
        // Given — a rate is not the only thing that can go below zero on a card
        ChargeRule negativeFlat = flat("BROKERAGE", -20.0, 10);
        ChargeRule negativePerUnit = rule("SEBI_FEE", ChargeBasis.PER_UNIT, 20);
        negativePerUnit.setPerUnitAmount(-0.05);
        ChargeRule negativeFloor = flat("DP", 13.5, 30);
        negativeFloor.setMinAmount(-1.0);
        ChargeRule negativeCap = flat("STT", 100.0, 40);
        negativeCap.setMaxAmount(-1.0);

        // When / Then
        assertThatThrownBy(() -> validator.validate(
                        schedule(negativeFlat, negativePerUnit, negativeFloor, negativeCap)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("negative flat amount")
                .hasMessageContaining("negative per unit amount")
                .hasMessageContaining("negative minimum amount")
                .hasMessageContaining("negative maximum amount");
    }

    @Test
    void validate_whenAnAmountIsZero_passes() {
        // Given — zero is a real rate, not a missing one. A discount broker's delivery brokerage
        // genuinely is nothing, and rejecting it would make the commonest card in India unpublishable.
        ChargeRule free = flat("BROKERAGE", 0.0, 10);

        assertThatCode(() -> validator.validate(schedule(free))).doesNotThrowAnyException();
    }

    @Test
    void validate_whenBandsAreDeclaredOutOfOrder_stillJudgesThemOnTheirBounds() {
        // Given — a card lists its highest band first. Bands are a set, not a sequence, so the
        // contiguity check has to sort before it compares rather than trusting the order authored.
        ChargeRule contiguous = rule("BROKERAGE", ChargeBasis.SLAB, 10);
        contiguous.setSlabs(List.of(slab(10000.0, null, 100.0), slab(0.0, 10000.0, 50.0)));

        ChargeRule gapped = rule("STT", ChargeBasis.SLAB, 20);
        gapped.setSlabs(List.of(slab(20000.0, null, 100.0), slab(0.0, 10000.0, 50.0)));

        // When / Then
        assertThatCode(() -> validator.validate(schedule(contiguous))).doesNotThrowAnyException();
        assertThatThrownBy(() -> validator.validate(schedule(gapped)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("gap");
    }

    // ---------------------------------------------------------------- instrument profiles

    @Test
    void validate_whenTheInstrumentProfileIsSound_passes() {
        // Given — a scheme's own charges are rules of exactly the same shape, read from a different
        // document. Validating only the broker's card would leave the source that carries exit load
        // — the one charge a rate card cannot express — entirely unchecked.
        assertThatCode(() -> validator.validate(profile(exitLoad()))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1, 0, 100})
    void validate_whenFreeUnitsAreNoShareOfTheLot_isRejected(double percent) {
        // Given
        ChargeRule load = exitLoad();
        load.setFreeUnitsPercent(percent);

        // When / Then
        assertThatThrownBy(() -> validator.validate(profile(load)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXIT_LOAD has free units of " + percent);
    }

    @Test
    void validate_whenFreeUnitsAreOnARuleNotPricedPerLot_isRejected() {
        // Given
        ChargeRule load = exitLoad();
        load.setFreeUnitsPercent(10.0);
        assertThatCode(() -> validator.validate(profile(load))).doesNotThrowAnyException();
        load.setPerLot(false);

        // When / Then
        assertThatThrownBy(() -> validator.validate(profile(load)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("not priced per lot");
    }

    @Test
    void validate_whenAProfileRuleNamesAnUncataloguedCode_isRejected() {
        // Given
        ChargeRule unknown = flat("MYSTERY_FEE", 10.0, 10);

        // When / Then — the profile is named, because that is the file whoever fixes it opens
        assertThatThrownBy(() -> validator.validate(profile(unknown)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("PARAGPARIKHFLEXICAP")
                .hasMessageContaining("MYSTERY_FEE");
    }

    @Test
    void validate_whenAProfileDeclaresNoRules_isRejected() {
        // Given — a profile exists to carry charges. An empty one satisfies the card's
        // requiresInstrumentProfile flag, so the gap stops being reported and nothing is charged.
        assertThatThrownBy(() -> validator.validate(profile()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no rules");
    }

    @Test
    void validate_whenAProfileChargesAPurchase_isRejected() {
        // Given — a purchase without a profile is not reported as a gap (W-666), so a load on entry would be missed in silence
        ChargeRule entryLoad = exitLoad();
        entryLoad.setSide(ChargeSide.BOTH);
        entryLoad.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));

        // When / Then
        assertThatThrownBy(() -> validator.validate(profile(entryLoad)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXIT_LOAD charges a purchase");
    }

    @Test
    void validate_whenAProfilesWindowIsInverted_isRejected() {
        // Given — same temporal rule as a rate card: a redemption backdated into a closed window is
        // priced by the load in force then, so the window has to mean something
        ChargeInstrumentEntity profile = profile(exitLoad());
        profile.setEndDate(profile.getStartDate().minusDays(1));

        assertThatThrownBy(() -> validator.validate(profile))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("precedes its start date");
    }

    // ---------------------------------------------------------------- fixtures

    private static ChargeInstrumentEntity profile(ChargeRule... rules) {
        ChargeInstrumentEntity profile = new ChargeInstrumentEntity();
        profile.setStockCode("PARAGPARIKHFLEXICAP");
        profile.setAssetType(AssetType.MUTUAL_FUND);
        profile.setStartDate(LocalDate.of(2025, 4, 1));
        profile.setStatus(EntityStatus.ACTIVE);
        profile.setRules(new ArrayList<>(Arrays.asList(rules)));
        return profile;
    }

    private static ChargeRule exitLoad() {
        ChargeRule rule = rule("EXIT_LOAD", ChargeBasis.TURNOVER, 15);
        rule.setSide(ChargeSide.SELL);
        rule.setEvents(Set.of(ChargeEvent.SELL));
        rule.setEligibility("#holdingDays < 365");
        rule.setRate(1.0);
        rule.setPerLot(true);
        return rule;
    }


    private static ChargeScheduleEntity schedule(ChargeRule... rules) {
        ChargeScheduleEntity schedule = new ChargeScheduleEntity();
        schedule.setScheduleCode("ZERODHA_EQ_DELIVERY_2025_04");
        schedule.setBrokerName(BrokerName.ZERODHA);
        schedule.setStartDate(LocalDate.of(2025, 4, 1));
        schedule.setStatus(EntityStatus.ACTIVE);
        schedule.setRules(new ArrayList<>(Arrays.asList(rules)));
        return schedule;
    }

    private static ChargeScheduleEntity statutory(ChargeRule... rules) {
        ChargeScheduleEntity schedule = schedule(rules);
        schedule.setScheduleCode("STATUTORY_EQ_DELIVERY_2025_04");
        schedule.setBrokerName(null);
        return schedule;
    }

    private static ChargeRule rule(String code, ChargeBasis basis, int order) {
        ChargeRule rule = new ChargeRule();
        rule.setCode(code);
        rule.setDisplayName(code);
        rule.setCategory(ChargeCategory.BROKERAGE);
        rule.setBasis(basis);
        rule.setSide(ChargeSide.BOTH);
        rule.setEvents(Set.of(ChargeEvent.BUY, ChargeEvent.SELL));
        rule.setAmountBasis(AmountBasis.TURNOVER);
        rule.setOrder(order);
        rule.setActive(true);
        return rule;
    }

    private static ChargeRule flat(String code, double amount, int order) {
        ChargeRule rule = rule(code, ChargeBasis.FLAT, order);
        rule.setFlatAmount(amount);
        return rule;
    }

    private static ChargeRule derived(String code, int order, List<String> baseCodes) {
        ChargeRule rule = rule(code, ChargeBasis.DERIVED, order);
        rule.setRate(18.0);
        rule.setBaseCodes(baseCodes);
        return rule;
    }

    private static ChargeRule brokerage() {
        return flat("BROKERAGE", 20.0, 10);
    }

    private static ChargeRule gst() {
        return derived("GST", 100, List.of("BROKERAGE"));
    }

    private static ChargeSlab slab(Double from, Double to, Double flatAmount) {
        return new ChargeSlab(from, to, null, flatAmount);
    }

    private static ChargeCatalogueEntity catalogued(String code) {
        ChargeCatalogueEntity entry = new ChargeCatalogueEntity();
        entry.setCode(code);
        entry.setStatus(EntityStatus.ACTIVE);
        return entry;
    }

    @Test
    void validate_whenACardHasProblems_listsEachWithItsChargeAndField() {
        // Given
        ChargeScheduleEntity undated = schedule();
        undated.setStartDate(null);
        ChargeScheduleEntity backwards = schedule(brokerage());
        backwards.setEndDate(LocalDate.of(2025, 3, 1));
        ChargeScheduleEntity plan = statutory(flat("STT", 1.0, 10));
        plan.setPlanCode("PLAN_A");
        plan.setRequiresInstrumentProfile(true);
        ChargeScheduleEntity kind = schedule(brokerage());
        kind.setAssetType(AssetType.EQUITY);
        kind.setInstrumentKind(InstrumentKind.MUTUAL_FUND);
        ChargeRule entryLoad = exitLoad();
        entryLoad.setEvents(Set.of(ChargeEvent.BUY));

        // When / Then
        assertThat(problems(() -> validator.validate(undated))).containsExactly(tuple(Kind.MISSING, null, "startDate"), tuple(Kind.MISSING, null, "rules"));
        assertThat(problems(() -> validator.validate(backwards))).containsExactly(tuple(Kind.DATES_OUT_OF_ORDER, null, "endDate"));
        assertThat(problems(() -> validator.validate(plan))).containsExactly(tuple(Kind.NOT_EXPECTED, null, "planCode"),
                tuple(Kind.NOT_EXPECTED, null, "requiresInstrumentProfile"));
        assertThat(problems(() -> validator.validate(kind))).containsExactly(tuple(Kind.KIND_DIFFERS, null, "instrumentKind"));
        assertThat(problems(() -> validator.validate(profile(entryLoad)))).containsExactly(tuple(Kind.NOT_EXPECTED, "EXIT_LOAD", "events"));
        assertThat(problems(() -> validator.validate(schedule(brokerage(), flat("BROKERAGE", 30.0, 20), flat("STAMPS", 1.0, 30)))))
                .containsExactly(tuple(Kind.CODE_TWICE, "BROKERAGE", "code"), tuple(Kind.CODE_NOT_KNOWN, "STAMPS", "code"));
    }

    @Test
    void validate_whenARuleHasProblems_listsEachWithItsField() {
        // Given
        ChargeRule negative = flat("DP", -1.0, 10);
        negative.setMinAmount(-1.0);
        negative.setMaxAmount(-1.0);
        ChargeRule both = flat("DP", 20.0, 10);
        both.setRate(1.0);
        ChargeRule neither = flat("DP", 20.0, 10);
        neither.setAggregator(AggregatorType.MIN);
        ChargeRule gap = rule("DP", ChargeBasis.SLAB, 10);
        gap.setSlabs(List.of(slab(5.0, 10.0, 1.0), slab(20.0, 30.0, 1.0)));
        ChargeRule free = exitLoad();
        free.setFreeUnitsPercent(100.0);
        free.setPerLot(false);
        ChargeRule unread = flat("DP", 1.0, 10);
        unread.setEligibility("#(");
        ChargeRule unknown = flat("DP", 1.0, 10);
        unknown.setEligibility("#moonPhase > 1");

        // When / Then
        assertThat(ruleProblems(rule("DP", ChargeBasis.TURNOVER, 10))).containsExactly(tuple(Kind.MISSING, "DP", "rate"));
        assertThat(ruleProblems(rule("DP", ChargeBasis.FLAT, 10))).containsExactly(tuple(Kind.MISSING, "DP", "flatAmount"));
        assertThat(ruleProblems(rule("DP", ChargeBasis.PER_UNIT, 10))).containsExactly(tuple(Kind.MISSING, "DP", "perUnitAmount"));
        assertThat(ruleProblems(rule("DP", ChargeBasis.SLAB, 10))).containsExactly(tuple(Kind.MISSING, "DP", "slabs"));
        assertThat(ruleProblems(rule("DP", ChargeBasis.FORMULA, 10))).containsExactly(tuple(Kind.MISSING, "DP", "formula"));
        assertThat(ruleProblems(negative)).containsExactly(tuple(Kind.BELOW_NIL, "DP", "flatAmount"), tuple(Kind.BELOW_NIL, "DP", "minAmount"),
                tuple(Kind.BELOW_NIL, "DP", "maxAmount"));
        assertThat(ruleProblems(both)).containsExactly(tuple(Kind.MISSING, "DP", "aggregator"));
        assertThat(ruleProblems(neither)).containsExactly(tuple(Kind.NOT_EXPECTED, "DP", "aggregator"));
        assertThat(ruleProblems(gap)).hasSize(3).containsOnly(tuple(Kind.BANDS_DO_NOT_FIT, "DP", "slabs"));
        assertThat(ruleProblems(free)).containsExactly(tuple(Kind.FREE_UNITS_OUT_OF_RANGE, "EXIT_LOAD", "freeUnitsPercent"),
                tuple(Kind.NOT_EXPECTED, "EXIT_LOAD", "freeUnitsPercent"));
        assertThat(ruleProblems(unread)).containsExactly(tuple(Kind.NOT_READ, "DP", "eligibility"));
        assertThat(ruleProblems(unknown)).containsExactly(tuple(Kind.NAME_NOT_KNOWN, "DP", "eligibility"));
        assertThat(ruleProblems(derived("GST", 10, List.of()))).containsExactly(tuple(Kind.MISSING, "GST", "baseCodes"));
        assertThat(ruleProblems(derived("GST", 10, List.of("STT")))).containsExactly(tuple(Kind.BASE_NOT_ON_THE_CARD, "GST", "baseCodes"));
        assertThat(problems(() -> validator.validate(schedule(brokerage(), derived("GST", 5, List.of("BROKERAGE"))))))
                .containsExactly(tuple(Kind.BASE_WORKED_OUT_LATER, "GST", "baseCodes"));
    }

    @Test
    void validate_whenACardIsInvalid_namesItAndSaysEachProblemInTheSentence() {
        // Given
        ChargeScheduleEntity card = schedule(rule("STT", ChargeBasis.TURNOVER, 10), flat("DP", -1.0, 20));

        // When / Then
        assertThatThrownBy(() -> validator.validate(card)).hasMessage("Charge schedule ZERODHA_EQ_DELIVERY_2025_04 is invalid: "
                + "rule STT is TURNOVER but declares no rate; rule DP has a negative flat amount");
        assertThat(RefusalFacts.of(() -> validator.validate(card))).isInstanceOfSatisfying(RateCardRefusal.class, refusal -> {
            assertThat(refusal.reason()).isEqualTo(RateCardRefusal.Reason.INVALID);
            assertThat(refusal.code()).contains("ZERODHA_EQ_DELIVERY_2025_04");
            assertThat(refusal.clashes()).isEmpty();
        });
    }

    private List<Tuple> ruleProblems(ChargeRule rule) {
        return problems(() -> validator.validate(schedule(rule)));
    }

    private static List<Tuple> problems(ThrowingCallable refused) {
        return ((RateCardRefusal) RefusalFacts.of(refused)).problems().stream()
                .map(problem -> tuple(problem.kind(), problem.chargeCode().orElse(null), problem.field())).toList();
    }
}
