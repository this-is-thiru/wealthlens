package com.thiru.wealthlens.portfolio.charges.engine;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.context.LotSlice;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AggregatorType;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeRuleSource;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeSide;
import com.thiru.wealthlens.portfolio.charges.dto.enums.RoundingPolicy;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeRule;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Prices one chargeable event: resolve the rate card, select the rules that apply, evaluate them in
 * order, and assemble the lines.
 *
 * <h2>Why the modifiers live here and not in the calculators</h2>
 * A calculator returns a raw amount and nothing else. Floors, caps, the choice between a rate and a
 * flat fee, and rounding are applied by this class, in one place, in a fixed order. Spread across
 * seven calculators they would drift, and rounding applied twice compounds into paise of
 * disagreement with a real contract note.
 *
 * <h2>Why an empty result carries a reason</h2>
 * Charging nothing is a legitimate outcome — a bonus allotment is issued free — and so is having no
 * rate card on file for the date. Those are the same number and completely different facts, so
 * every empty computation names which one it was rather than returning a bare zero.
 *
 * <h2>Three sources of rules, one ordered evaluation</h2>
 * The broker's card, the statutory card (which names no broker, D-380) and the instrument's own
 * profile are resolved separately and merged into a single list sorted by {@code order}, rather than
 * evaluated one after the other. That is what lets a derived rule on one source include another
 * source's line in its base: GST on the statutory card taxes the broker's brokerage.
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class ChargeEngine {

    /** What {@link #withInstrumentAttributes} publishes from a scheme's profile alone. */
    private static final Set<String> SCHEME_ATTRIBUTES = Set.of("equityOriented", "fundCategory", "planType", "amc");

    /** Rules are evaluated in this order, and a derived rule may only read what precedes it. */
    private static final Comparator<SourcedRule> EVALUATION_ORDER = Comparator
            .comparingInt((SourcedRule sourced) -> sourced.rule().getOrder())
            .thenComparing(sourced -> sourced.rule().getCode(), Comparator.nullsLast(Comparator.naturalOrder()));

    private final ChargeScheduleResolver scheduleResolver;
    private final ChargeInstrumentResolver instrumentResolver;
    private final ChargeCalculatorRegistry calculatorRegistry;
    private final ChargeFormulaEvaluator formulaEvaluator;
    private final InstrumentAttributes instrumentAttributes;

    /**
     * What this event costs, line by line.
     *
     * @throws BadRequestException if a rule cannot be priced unambiguously — a rate card defect is
     *                             surfaced rather than absorbed into a zero
     */
    public ChargeComputation compute(ChargeContext trade) {
        if (trade == null) {
            throw new IllegalArgumentException("Charge context must not be null");
        }
        ChargeContext context = instrumentAttributes.describe(trade);

        ChargeScheduleEntity schedule = scheduleResolver.resolve(context).orElse(null);
        if (schedule == null) {
            log.warn("No charge schedule resolved for broker={}, assetType={}, segment={} on {}; "
                            + "transaction {} accrues no charges and is recorded as a gap",
                    context.brokerName(), context.assetType(), context.segment(),
                    context.transactionDate(), context.transactionId());
            return ChargeComputation.empty(ChargeResolution.NO_SCHEDULE);
        }

        ChargeScheduleEntity statutory = scheduleResolver.resolveStatutory(context).orElse(null);
        ChargeInstrumentEntity instrument = resolveInstrument(schedule, context);
        ChargeContext enriched = withInstrumentAttributes(context, instrument);
        List<SourcedRule> rules = applicableRules(new Cards(schedule, statutory), instrument, enriched);
        boolean profileMissing = schedule.isRequiresInstrumentProfile() && instrument == null && needsProfile(rules, context);
        if (profileMissing) {
            // Recorded on the computation as well: a missing profile silently disables a statutory charge, because the
            // securities transaction tax rule's eligibility reads #equityOriented, and an unset variable makes it quietly false.
            log.warn("Charge schedule {} expects an instrument profile for {} but none is in force on {};"
                            + " broker charges priced, scheme charges omitted",
                    schedule.getScheduleCode(), context.stockCode(), context.transactionDate());
        }

        ChargeAccumulator accumulator = new ChargeAccumulator();
        for (SourcedRule sourced : rules) {
            evaluate(sourced, enriched, accumulator);
        }

        List<ChargeLine> lines = accumulator.lines();
        if (lines.isEmpty()) {
            return ChargeComputation.empty(emptyResolution(context, statutory == null, profileMissing,
                    accumulator.hasNotPriced()));
        }

        BigDecimal total = ChargeRounding.apply(accumulator.total(), RoundingPolicy.HALF_UP_2);
        return new ChargeComputation(
                schedule.getId(), schedule.getScheduleCode(),
                statutory == null ? null : statutory.getId(),
                statutory == null ? null : statutory.getScheduleCode(),
                instrument == null ? null : instrument.getId(),
                pricedResolution(statutory == null, profileMissing, accumulator.hasNotPriced()),
                List.copyOf(lines), total.doubleValue());
    }

    /**
     * Looked up only where the card says a profile is expected. Equity cards carry no scheme-level
     * charges, and this runs once per transaction.
     */
    private ChargeInstrumentEntity resolveInstrument(ChargeScheduleEntity schedule, ChargeContext context) {
        if (!schedule.isRequiresInstrumentProfile()) {
            return null;
        }

        return instrumentResolver.resolve(context).orElse(null);
    }

    /**
     * Whether a scheme's profile could change what this trade is charged. A profile charges no purchase
     * ({@link com.thiru.wealthlens.portfolio.charges.service.ChargeScheduleValidator} refuses a rule that would), so a purchase
     * needs one only when a card's rule turns on a fact of the scheme (W-666).
     */
    private boolean needsProfile(List<SourcedRule> rules, ChargeContext context) {
        return context.event() != ChargeEvent.BUY || rules.stream()
                .flatMap(sourced -> formulaEvaluator.referencedVariables(sourced.rule().getEligibility()).stream())
                .anyMatch(SCHEME_ATTRIBUTES::contains);
    }

    /**
     * Publishes the scheme's own facts so a rule's eligibility can read them. Without this the rule
     * "securities transaction tax applies to equity-oriented funds but not debt funds" cannot be
     * expressed at all.
     *
     * <p>The instrument wins over anything the caller supplied under the same name: it is the source
     * of truth for its own attributes.
     */
    private static ChargeContext withInstrumentAttributes(ChargeContext context, ChargeInstrumentEntity instrument) {
        if (instrument == null) {
            return context;
        }

        Map<String, Object> attributes = new HashMap<>();
        if (context.attributes() != null) {
            attributes.putAll(context.attributes());
        }
        putIfPresent(attributes, "equityOriented", instrument.getEquityOriented());
        putIfPresent(attributes, "fundCategory", name(instrument.getFundCategory()));
        putIfPresent(attributes, "planType", name(instrument.getPlanType()));
        putIfPresent(attributes, "amc", instrument.getAmc());

        return context.withAttributes(attributes);
    }

    private static void putIfPresent(Map<String, Object> attributes, String name, Object value) {
        if (value != null) {
            attributes.put(name, value);
        }
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    /**
     * Why nothing was charged. A deliberate exemption, a card with no applicable rule, a missing
     * statutory card and a missing scheme profile are the same number and four different facts.
     */
    private static ChargeResolution emptyResolution(
            ChargeContext context, boolean statutoryMissing, boolean profileMissing, boolean ruleNotPriced) {
        if (isFreeAllotment(context)) {
            return ChargeResolution.CORPORATE_ACTION_EXEMPT;
        }
        if (statutoryMissing || profileMissing || ruleNotPriced) {
            return pricedResolution(statutoryMissing, profileMissing, ruleNotPriced);
        }
        return ChargeResolution.NO_MATCHING_RULES;
    }

    /**
     * A missing statutory card is reported before a missing scheme profile when both are absent: it
     * leaves out the law's charges on every trade in the scope, a profile only one scheme's; and either before
     * a rule priced at nothing for want of a fact, which leaves out one charge of this trade (W-382b, D-1090).
     */
    private static ChargeResolution pricedResolution(boolean statutoryMissing, boolean profileMissing, boolean ruleNotPriced) {
        if (statutoryMissing) {
            return ChargeResolution.NO_STATUTORY_SCHEDULE;
        }
        if (profileMissing) {
            return ChargeResolution.NO_INSTRUMENT_PROFILE;
        }
        return ruleNotPriced ? ChargeResolution.RULE_NOT_PRICED : ChargeResolution.RESOLVED;
    }

    /**
     * The rules this event attracts, in evaluation order.
     *
     * <p>Eligibility is deliberately not applied here. A predicate may read the charges already
     * applied, and a per-lot predicate is answered differently for each lot — both need the running
     * evaluation, so the question is asked at the point the rule is priced.
     */
    private static List<SourcedRule> applicableRules(
            Cards cards, ChargeInstrumentEntity instrument, ChargeContext context) {

        Stream<SourcedRule> fromSchedule = sourced(cards.broker().getRules(), ChargeRuleSource.SCHEDULE);
        Stream<SourcedRule> fromStatutory = cards.statutory() == null
                ? Stream.empty()
                : sourced(cards.statutory().getRules(), ChargeRuleSource.STATUTORY);
        Stream<SourcedRule> fromInstrument = instrument == null
                ? Stream.empty()
                : sourced(instrument.getRules(), ChargeRuleSource.INSTRUMENT);

        List<SourcedRule> applicable = Stream.of(fromSchedule, fromStatutory, fromInstrument)
                .flatMap(stream -> stream)
                .filter(sourced -> sourced.rule().isActive())
                .filter(sourced -> declaresEvent(sourced.rule(), context))
                .filter(sourced -> sideMatches(sourced.rule(), context))
                .filter(sourced -> survivesCorporateActionExemption(sourced.rule(), context))
                .toList();

        List<SourcedRule> ordered = resolveOverrides(applicable, cards).stream().sorted(EVALUATION_ORDER).toList();
        rejectLateBaseCodes(ordered);
        return ordered;
    }

    /**
     * A derived rule reads only the lines priced before it. Within one source the validator rejects
     * a late base when the card is written, and the engine degrades rather than throws. Across
     * sources the validator cannot see, so a base line from another source ordered after its derived
     * rule would drop out of the base without a word. Refused instead, naming both rules.
     */
    private static void rejectLateBaseCodes(List<SourcedRule> ordered) {
        for (int i = 0; i < ordered.size(); i++) {
            SourcedRule sourced = ordered.get(i);
            ChargeRule derived = sourced.rule();
            if (derived.getBasis() != ChargeBasis.DERIVED || derived.getBaseCodes() == null) {
                continue;
            }
            for (SourcedRule later : ordered.subList(i + 1, ordered.size())) {
                if (later.source() != sourced.source() && derived.getBaseCodes().contains(later.rule().getCode())) {
                    throw new BadRequestException("Charge rule " + derived.getCode() + " (order "
                            + derived.getOrder() + ") taxes " + later.rule().getCode() + ", which is priced after it"
                            + " (order " + later.rule().getOrder() + "), so that line would be left out of its base."
                            + " Order the base before the rule that reads it.");
                }
            }
        }
    }

    /**
     * When both sources declare the same code, the instrument wins and the card's rule is skipped.
     *
     * <p>The more specific source overrides the more general, which is how the schedule resolver
     * already ranks cards. It is also the only safe default: applying both would charge the same
     * thing twice, and silently.
     *
     * <p>Overrides are resolved among the rules that actually apply, not across every rule declared.
     * A scheme's exit load levied on redemption alone drops out on a purchase, and suppressing the
     * broker's rule alongside it would lose a charge that does apply.
     *
     * <p>The broker's card and the statutory card declaring the same code is refused (D-381 D2a):
     * applying both charges the tax twice, and letting either win would hide a card defect.
     */
    private static Collection<SourcedRule> resolveOverrides(List<SourcedRule> applicable, Cards cards) {
        Map<String, SourcedRule> byCode = new LinkedHashMap<>();

        for (SourcedRule sourced : applicable) {
            SourcedRule existing = byCode.putIfAbsent(sourced.rule().getCode(), sourced);
            if (existing == null) {
                continue;
            }
            if (EnumSet.of(existing.source(), sourced.source())
                    .equals(EnumSet.of(ChargeRuleSource.SCHEDULE, ChargeRuleSource.STATUTORY))) {
                throw new BadRequestException("Charge code " + sourced.rule().getCode()
                        + " is declared on both the broker's card " + cards.broker().getScheduleCode()
                        + " and the statutory card " + cards.statutory().getScheduleCode()
                        + ", so it would be charged twice. Remove it from one of them.");
            }
            if (sourced.source() == ChargeRuleSource.INSTRUMENT && existing.source() != ChargeRuleSource.INSTRUMENT) {
                byCode.put(sourced.rule().getCode(), sourced);
                log.debug("Instrument rule {} overrides the schedule's rule of the same code",
                        sourced.rule().getCode());
            }
        }
        return byCode.values();
    }

    private static Stream<SourcedRule> sourced(List<ChargeRule> rules, ChargeRuleSource source) {
        return rules == null ? Stream.empty() : rules.stream().map(rule -> new SourcedRule(rule, source));
    }

    /** A rule naming no event applies to none. Charges are opted into explicitly, never inferred. */
    private static boolean declaresEvent(ChargeRule rule, ChargeContext context) {
        return rule.getEvents() != null && rule.getEvents().contains(context.event());
    }

    private static boolean sideMatches(ChargeRule rule, ChargeContext context) {
        ChargeSide side = rule.getSide();
        if (side == null || side == ChargeSide.BOTH) {
            return true;
        }
        return context.event() != null && side.name().equals(context.event().name());
    }

    /**
     * Bonus shares, split allotments and demerger entitlements are issued free, so a rule reaches such an
     * allotment only by declaring that it should: charging free shares takes money the user never spent.
     */
    private static boolean survivesCorporateActionExemption(ChargeRule rule, ChargeContext context) {
        return !isFreeAllotment(context) || rule.isAppliesToCorporateActions();
    }

    /** A sale a corporate action caused, such as a buyback tender, settles on the exchange and is charged as any sale (W-212). */
    private static boolean isFreeAllotment(ChargeContext context) {
        return context.isCorporateAction() && context.event() != ChargeEvent.SELL;
    }

    private void evaluate(SourcedRule sourced, ChargeContext context, ChargeAccumulator accumulator) {
        ChargeRule rule = sourced.rule();
        rejectAmbiguousRule(rule);

        if (!rule.isPerLot()) {
            evaluateOnce(sourced, context, accumulator);
            return;
        }

        // Per lot, because a charge conditioned on holding period is answered per lot. A redemption
        // spanning lots of different ages attracts a different amount on each, and averaging over
        // the transaction can be wrong by the whole charge rather than by a rounding error.
        List<LotSlice> lots = context.lots() == null ? List.of() : context.lots();
        for (LotSlice lot : lots) {
            ruleOnPurchase(sourced, context, lot).ifPresent(bought ->
                    evaluateOnce(bought, lotContext(bought.rule(), context, lot), accumulator));
        }
    }

    /**
     * The scheme's rule as it stood when the lot was bought: a fund changes its exit load for later investments only, so units keep
     * the load they were bought under (W-303c C1a). A lot older than the scheme's first profile takes the sale day's rule; a
     * profile that did not carry the charge levies none.
     */
    private Optional<SourcedRule> ruleOnPurchase(SourcedRule sourced, ChargeContext context, LotSlice lot) {
        if (sourced.source() != ChargeRuleSource.INSTRUMENT) {
            return Optional.of(sourced);
        }
        ChargeInstrumentEntity bought = instrumentResolver.resolve(context.stockCode(), lot.acquisitionDate()).orElse(null);
        if (bought == null) {
            return Optional.of(sourced);
        }
        Optional<SourcedRule> rule = sourced(bought.getRules(), ChargeRuleSource.INSTRUMENT)
                .filter(candidate -> candidate.rule().getCode().equals(sourced.rule().getCode()))
                .filter(candidate -> candidate.rule().isActive())
                .filter(candidate -> declaresEvent(candidate.rule(), context))
                .filter(candidate -> sideMatches(candidate.rule(), context))
                .findFirst();
        rule.ifPresent(candidate -> rejectAmbiguousRule(candidate.rule()));
        return rule;
    }

    private void evaluateOnce(SourcedRule sourced, ChargeContext context, ChargeAccumulator accumulator) {
        ChargeRule rule = sourced.rule();
        if (lacksFundShares(rule, context)) {
            accumulator.notPriced(rule.getCode());
            return;
        }
        if (!formulaEvaluator.matches(rule.getEligibility(), context, accumulator)) {
            return;
        }

        BigDecimal base = baseAmountOf(rule, context, accumulator);
        BigDecimal raw = calculatorRegistry.get(rule.getBasis()).compute(rule, context, accumulator);
        BigDecimal amount = ChargeRounding.apply(applyModifiers(rule, raw), rule.getRounding());

        accumulator.add(lineOf(sourced, base, amount));
    }

    /** Whether the rule turns on a fund's holdings shares that are not registered: a gap to report, never a charge of nothing (W-651). */
    private boolean lacksFundShares(ChargeRule rule, ChargeContext context) {
        return formulaEvaluator.referencedVariables(rule.getEligibility()).stream()
                .anyMatch(name -> InstrumentAttributes.FUND_SHARES.contains(name) && !context.attributes().containsKey(name));
    }

    /**
     * The §5.5 contract: aggregator, then floor and cap, then rounding — in that order, exactly
     * once each.
     *
     * <p>The order is observable rather than academic. A rate of 30 capped by a flat 20 and then
     * floored at 25 gives 25; applying the floor first gives 20. Rounding last is what keeps a
     * stored amount equal to the one a contract note shows.
     */
    private static BigDecimal applyModifiers(ChargeRule rule, BigDecimal raw) {
        BigDecimal amount = raw;

        if (rule.getAggregator() != null && rule.getFlatAmount() != null) {
            BigDecimal flat = BigDecimal.valueOf(rule.getFlatAmount());
            amount = rule.getAggregator() == AggregatorType.MIN ? amount.min(flat) : amount.max(flat);
        }
        if (rule.getMinAmount() != null) {
            amount = amount.max(BigDecimal.valueOf(rule.getMinAmount()));
        }
        if (rule.getMaxAmount() != null) {
            amount = amount.min(BigDecimal.valueOf(rule.getMaxAmount()));
        }
        return amount;
    }

    /**
     * A rule carrying both a rate and a flat amount has to say which wins; unresolved, a mispriced card
     * would look exactly like a free trade (D7).
     */
    private static void rejectAmbiguousRule(ChargeRule rule) {
        if (rule.getRate() != null && rule.getFlatAmount() != null && rule.getAggregator() == null) {
            throw new BadRequestException("Charge rule " + rule.getCode()
                    + " declares both a rate and a flat amount but no aggregator, so which one applies"
                    + " is undefined. Declare MIN or MAX.");
        }
    }

    /** The amount the line was computed from, recorded so a stored charge can be re-derived. */
    private static BigDecimal baseAmountOf(ChargeRule rule, ChargeContext context, ChargeAccumulator accumulator) {
        if (rule.getBasis() == ChargeBasis.DERIVED) {
            return accumulator.sumOf(rule.getBaseCodes());
        }
        return BigDecimal.valueOf(context.amount(rule.effectiveAmountBasis()));
    }

    /**
     * The trade as one lot sees it.
     *
     * <p>Turnover is restated as what the lot's units fetched — its quantity at the sale's price — because a
     * holding-period charge such as an exit load is a percentage of the redemption value (PRD §4.4), not of what the
     * lot cost; the lot's own price, its cost, stays on the lot (W-303, D-619). Units the rule lets go free count in neither
     * the quantity nor the turnover (W-303b). {@code holdingDays} and {@code holdingMonths} are published so
     * an eligibility predicate can ask how long <em>this</em> lot was held. The other amount bases are carried
     * through unchanged; none of them is per-lot in the cash segment, which is the only segment Phase A prices.
     */
    private static ChargeContext lotContext(ChargeRule rule, ChargeContext context, LotSlice lot) {
        double units = rule.getFreeUnitsPercent() == null ? lot.quantity() : lot.unitsCharged(rule.getFreeUnitsPercent());
        Map<AmountBasis, Double> baseAmounts = new EnumMap<>(AmountBasis.class);
        if (context.baseAmounts() != null) {
            baseAmounts.putAll(context.baseAmounts());
        }
        baseAmounts.put(AmountBasis.TURNOVER, units * context.price());

        Map<String, Object> attributes = new HashMap<>();
        if (context.attributes() != null) {
            attributes.putAll(context.attributes());
        }
        attributes.put("holdingDays", lot.holdingDays(context.transactionDate()));
        attributes.put("holdingMonths", lot.holdingMonths(context.transactionDate()));

        return new ChargeContext(
                context.email(), context.transactionId(), context.orderId(), context.stockCode(), context.accountHolderId(),
                context.brokerName(), context.assetType(), context.segment(), context.exchange(),
                context.planCode(), context.event(), context.transactionDate(), context.corporateActionType(),
                units, context.price(), context.lotSize(), baseAmounts, List.of(lot), attributes);
    }

    /**
     * A rule paired with where it was read from.
     *
     * <p>The provenance is not written onto the rule itself: rules live inside cached schedule and
     * instrument entities, and stamping a field on them would mutate shared state through the
     * resolver cache.
     */
    private record SourcedRule(ChargeRule rule, ChargeRuleSource source) {
    }

    /** The broker's card, always present here, and the statutory card, where one resolved. */
    private record Cards(ChargeScheduleEntity broker, ChargeScheduleEntity statutory) {
    }

    private static ChargeLine lineOf(SourcedRule sourced, BigDecimal baseAmount, BigDecimal amount) {
        ChargeRule rule = sourced.rule();
        ChargeLine line = new ChargeLine();
        line.setCode(rule.getCode());
        line.setDisplayName(rule.getDisplayName());
        line.setCategory(rule.getCategory());
        line.setBasis(rule.getBasis());
        line.setSource(rule.getSource() == null ? sourced.source() : rule.getSource());
        line.setRate(rule.getRate());
        line.setBaseAmount(baseAmount.doubleValue());
        line.setAmount(amount.doubleValue());
        line.setTaxable(rule.isTaxable());
        return line;
    }
}
