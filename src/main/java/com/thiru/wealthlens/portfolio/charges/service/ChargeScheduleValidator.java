package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardProblem;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardProblem.Kind;
import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeFormulaEvaluator;
import com.thiru.wealthlens.portfolio.charges.engine.InstrumentAttributes;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeSlab;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Decides whether a rate card is safe to accept.
 *
 * <p>A rate card is data, so nothing checks it at compile time and a mistake in one survives until a
 * trade is priced — by which point it has been applied to a quarter of transactions and folded into
 * a cost basis. Everything here is a rejection the engine relies on: the orchestrator's ambiguous
 * rule (D7), a derived rule ordered before its own base, and an expression variable that does not
 * exist.
 *
 * <h2>Why every problem is reported at once</h2>
 * A seed file is authored by hand. Surfacing one failure per run turns fixing it into an afternoon
 * of re-running the application.
 *
 * <h2>Why expression variables are checked against a fixed vocabulary</h2>
 * {@code #equityOrientd} parses cleanly, evaluates to null, makes its rule's predicate false, and
 * disables a statutory charge permanently and silently. The cost of catching that is that a new
 * runtime fact has to be added here as well as published by the engine — a deliberate trade, per
 * ADR-24.
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class ChargeScheduleValidator {

    /**
     * Everything an expression may name: what {@code ChargeFormulaEvaluator} publishes, every
     * {@link AmountBasis} by lower-cased name, the instrument attributes the engine merges in, a fund's holdings shares, the
     * holding period it publishes per lot, and the account facts {@code AmcChargeService} publishes.
     */
    private static final Set<String> VOCABULARY = vocabulary();

    private final ChargeCatalogueRepository chargeCatalogueRepository;
    private final ChargeFormulaEvaluator formulaEvaluator;

    /**
     * @throws BadRequestException listing every problem found, naming the rule each belongs to
     */
    public void validate(ChargeScheduleEntity schedule) {
        boolean statutory = schedule.getBrokerName() == null;
        List<RateCardProblem> errors = validateCard(
                schedule.getStartDate(), schedule.getEndDate(), schedule.getRules(), statutory);
        if (statutory) {
            validateStatutoryScope(schedule, errors);
        }
        validateInstrumentKind(schedule, errors);

        if (!errors.isEmpty()) {
            throw RateCardRefusal.ofProblems(schedule.getScheduleCode(), errors, "Charge schedule " + schedule.getScheduleCode()
                    + " is invalid: " + RateCardProblem.joined(errors));
        }
    }

    /**
     * The same checks against a scheme's own charges.
     *
     * <p>A rule is a rule wherever it was authored, and the engine merges both sources into one
     * evaluation — so validating only the broker's card would leave exit load, the one charge a rate
     * card cannot express, unchecked. It is also the rule most worth checking: conditioned on a
     * holding period, a mistake in it is invisible on every redemption the condition excludes.
     *
     * @throws BadRequestException naming the scheme, because that is the file whoever fixes it opens
     */
    public void validate(ChargeInstrumentEntity instrument) {
        List<RateCardProblem> errors = validateCard(
                instrument.getStartDate(), instrument.getEndDate(), instrument.getRules(), false);
        validateChargesNoPurchase(instrument, errors);

        if (!errors.isEmpty()) {
            throw RateCardRefusal.ofProblems(instrument.getStockCode(), errors, "Charge instrument profile " + instrument.getStockCode()
                    + " is invalid: " + RateCardProblem.joined(errors));
        }
    }

    /** The engine reports no missing profile on a purchase (W-666), so a load on entry would go uncharged and nothing would say so. */
    private static void validateChargesNoPurchase(ChargeInstrumentEntity instrument, List<RateCardProblem> errors) {
        List<ChargeRule> rules = instrument.getRules() == null ? List.of() : instrument.getRules();
        rules.stream()
                .filter(rule -> rule.getEvents() != null && rule.getEvents().contains(ChargeEvent.BUY))
                .forEach(rule -> errors.add(RateCardProblem.ofRule(Kind.NOT_EXPECTED, rule.getCode(), "events", "charges a purchase, and a profile may charge a sale alone")));
    }

    /**
     * A card naming no broker is the statutory card (D-380, D-381): the law's charges, whoever the
     * broker is. A plan code and an instrument-profile requirement are the broker's terms, so such a
     * card may carry neither.
     */
    private static void validateStatutoryScope(ChargeScheduleEntity schedule, List<RateCardProblem> errors) {
        if (schedule.getPlanCode() != null) {
            errors.add(RateCardProblem.ofCard(Kind.NOT_EXPECTED, "planCode", "it names no broker, so it is a statutory card, and a statutory card cannot name plan "
                    + schedule.getPlanCode()));
        }
        if (schedule.isRequiresInstrumentProfile()) {
            errors.add(RateCardProblem.ofCard(Kind.NOT_EXPECTED, "requiresInstrumentProfile", "it names no broker, so it is a statutory card, and a statutory card cannot require an"
                    + " instrument profile"));
        }
    }

    /** A kind trades under one asset type, so a card naming it with another would never be chosen, and nothing would say so. */
    private static void validateInstrumentKind(ChargeScheduleEntity schedule, List<RateCardProblem> errors) {
        InstrumentKind kind = schedule.getInstrumentKind();
        if (kind != null && schedule.getAssetType() != kind.assetType()) {
            errors.add(RateCardProblem.ofCard(Kind.KIND_DIFFERS, "instrumentKind", "it names the kind " + kind + ", which trades as " + kind.assetType() + ", but its asset type is "
                    + schedule.getAssetType()));
        }
    }

    /**
     * Every problem with a validity window and a set of rules, whichever document carries them.
     *
     * @param statutory whether a derived rule's base may be declared on the broker's card instead
     */
    private List<RateCardProblem> validateCard(
            LocalDate startDate, LocalDate endDate, List<ChargeRule> declared, boolean statutory) {
        Set<String> catalogue = chargeCatalogueRepository.findByStatus(EntityStatus.ACTIVE).stream()
                .map(ChargeCatalogueEntity::getCode)
                .collect(Collectors.toSet());

        List<RateCardProblem> errors = new ArrayList<>();
        validateValidityWindow(startDate, endDate, errors);

        List<ChargeRule> rules = declared == null ? List.of() : declared;
        if (rules.isEmpty()) {
            // An empty card still resolves, and then prices every trade at zero — indistinguishable
            // from a broker that charges nothing. An empty profile is worse: it satisfies the card's
            // requiresInstrumentProfile flag, so the gap stops being reported as well.
            errors.add(RateCardProblem.ofCard(Kind.MISSING, "rules", "it declares no rules"));
        } else {
            validateRules(rules, catalogue, statutory, errors);
        }
        return errors;
    }

    private static void validateValidityWindow(LocalDate startDate, LocalDate endDate, List<RateCardProblem> errors) {
        if (startDate == null) {
            // Which card applies is decided by the window alone, so a card without one is never
            // selected for any trade.
            errors.add(RateCardProblem.ofCard(Kind.MISSING, "startDate", "it has no start date"));
            return;
        }
        if (endDate != null && endDate.isBefore(startDate)) {
            errors.add(RateCardProblem.ofCard(Kind.DATES_OUT_OF_ORDER, "endDate", "its end date " + endDate + " precedes its start date " + startDate));
        }
    }

    private void validateRules(
            List<ChargeRule> rules, Set<String> catalogue, boolean statutory, List<RateCardProblem> errors) {
        validateCodesAreUnique(rules, errors);

        Map<String, ChargeRule> byCode = new HashMap<>();
        rules.forEach(rule -> byCode.putIfAbsent(rule.getCode(), rule));

        for (ChargeRule rule : rules) {
            validateCatalogued(rule, catalogue, errors);
            validateBasisParameters(rule, errors);
            validateAmountsArePositive(rule, errors);
            validateAggregator(rule, errors);
            validateSlabs(rule, errors);
            validateFreeUnits(rule, errors);
            validateDerivedBase(rule, byCode, statutory ? catalogue : Set.of(), errors);
            validateExpression(rule, "formula", rule.getFormula(), errors);
            validateExpression(rule, "eligibility", rule.getEligibility(), errors);
        }
    }

    private static void validateCodesAreUnique(List<ChargeRule> rules, List<RateCardProblem> errors) {
        Set<String> seen = new HashSet<>();
        rules.stream()
                .map(ChargeRule::getCode)
                .filter(code -> !seen.add(code))
                .distinct()
                // A derived rule naming the code would silently draw on both.
                .forEach(code -> errors.add(new RateCardProblem(Kind.CODE_TWICE, Optional.of(code), "code", "code " + code + " is declared more than once")));
    }

    private static void validateCatalogued(ChargeRule rule, Set<String> catalogue, List<RateCardProblem> errors) {
        if (!catalogue.contains(rule.getCode())) {
            errors.add(RateCardProblem.ofRule(Kind.CODE_NOT_KNOWN, rule.getCode(), "code", "is not in the charge catalogue"));
        }
    }

    /** Each basis is arithmetic over one parameter; without it there is nothing to compute. */
    private static void validateBasisParameters(ChargeRule rule, List<RateCardProblem> errors) {
        switch (rule.getBasis()) {
            case TURNOVER, DERIVED -> requirePresent(rule, rule.getRate(), "rate", "rate", errors);
            case FLAT, SCOPED_FLAT -> requirePresent(rule, rule.getFlatAmount(), "flatAmount", "flat amount", errors);
            case PER_UNIT -> requirePresent(rule, rule.getPerUnitAmount(), "perUnitAmount", "per unit amount", errors);
            case SLAB -> requireBands(rule, errors);
            case FORMULA -> requireFormula(rule, errors);
        }
    }

    private static void requirePresent(ChargeRule rule, Double value, String field, String what, List<RateCardProblem> errors) {
        if (value == null) {
            errors.add(RateCardProblem.ofRule(Kind.MISSING, rule.getCode(), field, "is " + rule.getBasis() + " but declares no " + what));
        }
    }

    private static void requireBands(ChargeRule rule, List<RateCardProblem> errors) {
        if (rule.getSlabs() == null || rule.getSlabs().isEmpty()) {
            errors.add(RateCardProblem.ofRule(Kind.MISSING, rule.getCode(), "slabs", "is SLAB but declares no bands"));
        }
    }

    private static void requireFormula(ChargeRule rule, List<RateCardProblem> errors) {
        if (rule.getFormula() == null || rule.getFormula().isBlank()) {
            errors.add(RateCardProblem.ofRule(Kind.MISSING, rule.getCode(), "formula", "is FORMULA but declares no formula"));
        }
    }

    private static void validateAmountsArePositive(ChargeRule rule, List<RateCardProblem> errors) {
        rejectNegative(rule, rule.getRate(), "rate", "rate", errors);
        rejectNegative(rule, rule.getFlatAmount(), "flatAmount", "flat amount", errors);
        rejectNegative(rule, rule.getPerUnitAmount(), "perUnitAmount", "per unit amount", errors);
        rejectNegative(rule, rule.getMinAmount(), "minAmount", "minimum amount", errors);
        rejectNegative(rule, rule.getMaxAmount(), "maxAmount", "maximum amount", errors);
    }

    private static void rejectNegative(ChargeRule rule, Double value, String field, String what, List<RateCardProblem> errors) {
        if (value != null && value < 0) {
            // A charge that pays the user is a card error, not a discount.
            errors.add(RateCardProblem.ofRule(Kind.BELOW_NIL, rule.getCode(), field, "has a negative " + what));
        }
    }

    /**
     * D7. A rule carrying both a rate and a flat amount has to say which wins; unresolved, a mispriced
     * card would look like a free trade.
     */
    private static void validateAggregator(ChargeRule rule, List<RateCardProblem> errors) {
        boolean bothOperands = rule.getRate() != null && rule.getFlatAmount() != null;

        if (bothOperands && rule.getAggregator() == null) {
            errors.add(RateCardProblem.ofRule(Kind.MISSING, rule.getCode(), "aggregator", "declares both a rate and a flat amount but no"
                    + " aggregator, so which one applies is undefined"));
        }
        if (!bothOperands && rule.getAggregator() != null) {
            errors.add(RateCardProblem.ofRule(Kind.NOT_EXPECTED, rule.getCode(), "aggregator", "declares an aggregator but not both a rate and a"
                    + " flat amount to choose between"));
        }
    }

    /**
     * Bands are half-open and must tile the range: no trade may fall in two, and none in none — so the lowest band starts at
     * the basis's floor (open, or 0: turnover, quantity and holding days are never negative) and the top band is open (W-382b,
     * D-1090).
     */
    private static void validateSlabs(ChargeRule rule, List<RateCardProblem> errors) {
        List<ChargeSlab> slabs = rule.getSlabs();
        if (slabs == null || slabs.isEmpty()) {
            return;
        }

        List<ChargeSlab> ordered = slabs.stream()
                .sorted(Comparator.comparingDouble(slab -> floor(slab.getFromValue())))
                .toList();
        if (floor(ordered.getFirst().getFromValue()) > 0) {
            errors.add(RateCardProblem.ofRule(Kind.BANDS_DO_NOT_FIT, rule.getCode(), "slabs", "has no band below " + ordered.getFirst().getFromValue()));
        }
        if (ordered.getLast().getToValue() != null) {
            errors.add(RateCardProblem.ofRule(Kind.BANDS_DO_NOT_FIT, rule.getCode(), "slabs", "has no band from " + ordered.getLast().getToValue() + " upwards"));
        }

        for (int index = 1; index < ordered.size(); index++) {
            double previousCeiling = ceiling(ordered.get(index - 1).getToValue());
            double nextFloor = floor(ordered.get(index).getFromValue());

            if (nextFloor < previousCeiling) {
                errors.add(RateCardProblem.ofRule(Kind.BANDS_DO_NOT_FIT, rule.getCode(), "slabs", "has bands that overlap at " + nextFloor));
            } else if (nextFloor > previousCeiling) {
                // A trade landing in the gap charges nothing, and looks exactly like a trade that
                // genuinely attracts none.
                errors.add(RateCardProblem.ofRule(Kind.BANDS_DO_NOT_FIT, rule.getCode(), "slabs", "has a gap between its bands at " + previousCeiling));
            }
        }
    }

    /** Free units are a share of a lot's allotment, so a rule that never sees a lot cannot grant them. */
    private static void validateFreeUnits(ChargeRule rule, List<RateCardProblem> errors) {
        Double percent = rule.getFreeUnitsPercent();
        if (percent == null) {
            return;
        }
        if (percent <= 0 || percent >= 100) {
            errors.add(RateCardProblem.ofRule(Kind.FREE_UNITS_OUT_OF_RANGE, rule.getCode(), "freeUnitsPercent", "has free units of " + percent + " %, which must be between 0 and 100"));
        }
        if (!rule.isPerLot()) {
            errors.add(RateCardProblem.ofRule(Kind.NOT_EXPECTED, rule.getCode(), "freeUnitsPercent", "declares free units but is not priced per lot"));
        }
    }

    private static double floor(Double value) {
        return value == null ? Double.NEGATIVE_INFINITY : value;
    }

    private static double ceiling(Double value) {
        return value == null ? Double.POSITIVE_INFINITY : value;
    }

    /**
     * A derived rule reads the accumulator, which holds only what has already been applied. Naming
     * a code that evaluates later taxes a line that does not exist yet and quietly under-collects.
     *
     * @param elsewhere codes a base may name without this card declaring them: on a statutory card,
     *                  any catalogued code, because GST there taxes lines on the broker's card. Their
     *                  order is checked by the engine, which sees both cards
     */
    private static void validateDerivedBase(
            ChargeRule rule, Map<String, ChargeRule> byCode, Set<String> elsewhere, List<RateCardProblem> errors) {
        if (rule.getBasis() != ChargeBasis.DERIVED) {
            return;
        }

        List<String> baseCodes = rule.getBaseCodes();
        if (baseCodes == null || baseCodes.isEmpty()) {
            errors.add(RateCardProblem.ofRule(Kind.MISSING, rule.getCode(), "baseCodes", "is DERIVED but names no base codes"));
            return;
        }

        for (String baseCode : baseCodes) {
            ChargeRule base = byCode.get(baseCode);
            if (base == null && elsewhere.contains(baseCode)) {
                continue;
            }
            if (base == null) {
                errors.add(RateCardProblem.ofRule(Kind.BASE_NOT_ON_THE_CARD, rule.getCode(), "baseCodes", "names base code " + baseCode
                        + ", which the schedule does not declare"));
            } else if (base.getOrder() >= rule.getOrder()) {
                errors.add(RateCardProblem.ofRule(Kind.BASE_WORKED_OUT_LATER, rule.getCode(), "baseCodes", "names base code " + baseCode + ", whose order "
                        + base.getOrder() + " is not before its own order " + rule.getOrder()));
            }
        }
    }

    private void validateExpression(ChargeRule rule, String what, String expression, List<RateCardProblem> errors) {
        if (expression == null || expression.isBlank()) {
            return;
        }

        try {
            formulaEvaluator.validate(expression);
        } catch (BadRequestException e) {
            errors.add(RateCardProblem.ofRule(Kind.NOT_READ, rule.getCode(), what, "has an unparseable " + what + ": " + expression));
            return;
        }

        Set<String> unknown = formulaEvaluator.referencedVariables(expression).stream()
                .filter(name -> !VOCABULARY.contains(name))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (!unknown.isEmpty()) {
            errors.add(RateCardProblem.ofRule(Kind.NAME_NOT_KNOWN, rule.getCode(), what, what + " refers to " + unknown
                    + ", which the charge context does not carry"));
        }
    }

    private static Set<String> vocabulary() {
        Set<String> names = new LinkedHashSet<>(Set.of(
                "quantity", "price", "lotSize", "side", "corporateActionType", "charges",
                "equityOriented", "fundCategory", "planType", "amc", "holdingDays", "holdingMonths",
                "accountOpenedOn", "accountCompletedYears", "billingsPerYear"));
        Arrays.stream(AmountBasis.values())
                .map(basis -> basis.name().toLowerCase())
                .forEach(names::add);
        names.addAll(InstrumentAttributes.FUND_SHARES);
        return Set.copyOf(names);
    }
}
