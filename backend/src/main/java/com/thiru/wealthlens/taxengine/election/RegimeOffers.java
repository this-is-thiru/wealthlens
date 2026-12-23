package com.thiru.wealthlens.taxengine.election;

import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.ExercisedRegimeOption;
import com.thiru.wealthlens.taxengine.input.FilingFacts;
import com.thiru.wealthlens.taxengine.pipeline.NodeContext;
import com.thiru.wealthlens.taxengine.rules.condition.Condition;
import com.thiru.wealthlens.taxengine.rules.condition.ConditionContext;
import com.thiru.wealthlens.taxengine.rules.condition.HeadCode;
import com.thiru.wealthlens.taxengine.rules.condition.PersonType;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.pack.ConditionSet;
import com.thiru.wealthlens.taxengine.rules.pack.RulePack;
import com.thiru.wealthlens.taxengine.rules.regime.AfterWithdrawal;
import com.thiru.wealthlens.taxengine.rules.regime.BindingSpec;
import com.thiru.wealthlens.taxengine.rules.regime.ConditionSetId;
import com.thiru.wealthlens.taxengine.rules.regime.DeadlineSpec;
import com.thiru.wealthlens.taxengine.rules.regime.ElectionKind;
import com.thiru.wealthlens.taxengine.rules.regime.ElectionState;
import com.thiru.wealthlens.taxengine.rules.regime.RegimeSpec;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The regimes the year's pack offers an assessee ({@code DR 17} L3's {@code eligibleRegimes}; D-222).
 *
 * <p>A regime is offered where it applies to the person type, is in force in the year, is open to new entrants — or
 * is closed to them and the assessee is already in it (a grandfathered regime) — and every eligibility set is met.
 * The regime that applies with nothing done comes first, so a tie in price goes to it: a continuing one, else the default
 * ({@code REG-DEFAULT-001}).
 *
 * <p>Where a regime's binding applies to this assessee (2025 s.202(4)(a); 1961 s.115BAC(6)(i)), what is offered turns on the
 * option they entered from an earlier year (W-082e): one never withdrawn continues, and another regime is then open only by
 * withdrawing it; one whose withdrawals are used up is barred unless the pack's revival holds. Where the binding does not
 * apply, the choice is free every year, whatever was chosen before ({@code REG-OPTOUT-YEARLY-001}).
 *
 * <p>A regime chosen by the return's due date is barred on a return furnished later (W-626, {@code REG-OPTOUT-LATE-001}); a
 * continuing one is not, since nothing is chosen.
 */
public final class RegimeOffers {

    private RegimeOffers() {}

    /**
     * Every regime in the pack, offered or barred, the one that applies with nothing done first.
     *
     * @throws IllegalArgumentException if an earlier option entered does not fit the year or its pack, or a regime names an
     *     eligibility set the pack does not hold
     */
    public static List<RegimeOffer> of(RulePack pack, EngineInputs inputs) {
        if (pack == null || inputs == null) {
            throw new IllegalArgumentException("Regime offers need the pack and the inputs");
        }
        requireEarlierOptionsFit(pack, inputs);
        List<RegimeOffer> offers = pack.regimes().values().stream()
                .sorted(Comparator.comparing((RegimeSpec regime) -> !regime.isDefault())
                        .thenComparing(regime -> regime.code().value()))
                .map(regime -> offer(regime, pack, inputs))
                .toList();
        Optional<RegimeOffer.Continuing> continuing = offers.stream().filter(RegimeOffer.Continuing.class::isInstance)
                .map(RegimeOffer.Continuing.class::cast).findFirst();
        return continuing.map(stays -> Stream.concat(Stream.of(stays), offers.stream().filter(offer -> offer != stays)
                .map(offer -> offer instanceof RegimeOffer.Available open
                        ? new RegimeOffer.ByWithdrawal(open.regime(), stays.regime()) : offer)).toList()).orElse(offers);
    }

    /** The regime that applies where the assessee does nothing: a continuing one, else the default. */
    public static RegimeCode standing(RulePack pack, EngineInputs inputs) {
        return of(pack, inputs).stream().filter(RegimeOffer.Continuing.class::isInstance).map(RegimeOffer::code).findFirst()
                .orElseGet(() -> pack.regimes().values().stream().filter(RegimeSpec::isDefault).map(RegimeSpec::code).findFirst()
                        .orElseThrow(() -> new IllegalStateException("The pack for " + pack.taxYear().label() + " has no default")));
    }

    /** Why the option for {@code regime} cannot be exercised this year, its withdrawals being used up; empty where it can. */
    public static Optional<String> barredByWithdrawal(RegimeSpec regime, RulePack pack, EngineInputs inputs) {
        requireEarlierOptionsFit(pack, inputs);
        BindingSpec binding = regime.election().binding();
        ConditionContext facts = factsOf(regime, pack, inputs);
        Optional<ExercisedRegimeOption> exercised = Optional.ofNullable(inputs.ledgers().regimeOptionsExercised().get(regime.code()));
        if (!binding.appliesTo(facts) || exercised.flatMap(ExercisedRegimeOption::withdrawnFor).isEmpty()
                || binding.isUnlimitedWithdrawals() || binding.maxWithdrawals() > 1) {
            return Optional.empty();
        }
        boolean barred = switch (binding.afterWithdrawal()) {
            case AfterWithdrawal.MayReElect ignored -> false;
            case AfterWithdrawal.PermanentlyIneligible ignored -> true;
            case AfterWithdrawal.IneligibleUnless unless -> !unless.revival().holds(facts);
        };
        return barred ? Optional.of(regime.code() + " was chosen for " + exercised.get().chosenFor().label() + " and withdrawn for "
                + exercised.get().withdrawnFor().orElseThrow().label() + ", so it cannot be chosen again while you have business income")
                : Optional.empty();
    }

    /**
     * Why the option for {@code regime} can no longer be exercised, the return being later than the day the pack sets for it;
     * empty where it can, and where an earlier choice continues. A revised return keeps the option its first one chose in time and
     * cannot choose it anew (W-631 C2a). Late is {@link com.thiru.wealthlens.taxengine.input.FilingFacts#lateBecause},
     * against the draft's due date, which the Department often extends.
     */
    public static Optional<String> barredByDeadline(RegimeSpec regime, RulePack pack, EngineInputs inputs) {
        if (!(regime.election().deadline() instanceof DeadlineSpec.ReturnDueDate deadline)) {
            return Optional.empty();
        }
        Optional<RegimeCode> firstReturnRegime = inputs.filing().revisedReturn().map(FilingFacts.RevisedReturn::firstReturnRegime);
        if (firstReturnRegime.filter(first -> !first.equals(regime.code())).isPresent()) {
            return Optional.of(regime.code() + " had to be chosen in a return furnished by " + inputs.filing().dueDate() + ", under s."
                    + deadline.section() + ", and the first return used " + firstReturnRegime.get()
                    + "; nothing found lets a revised return change to it");
        }
        Optional<String> late = inputs.filing().lateBecause(inputs.asOfDate());
        if (late.isEmpty() || continues(regime, factsOf(regime, pack, inputs), inputs)) {
            return Optional.empty();
        }
        return Optional.of(regime.code() + " had to be chosen by " + inputs.filing().dueDate() + ", the day the return is due under s."
                + deadline.section() + ", and " + late.get() + deadline.reading().map(reading -> ". " + reading).orElse(""));
    }

    private static boolean continues(RegimeSpec regime, ConditionContext facts, EngineInputs inputs) {
        BindingSpec binding = regime.election().binding();
        return binding.appliesTo(facts) && binding.bindsSubsequentYears()
                && Optional.ofNullable(inputs.ledgers().regimeOptionsExercised().get(regime.code()))
                        .filter(option -> option.withdrawnFor().isEmpty()).isPresent();
    }

    /**
     * What an election's conditions read: the person's facts, and the business head where the year has intraday trades, whether
     * they made a profit or a loss (W-448). Known from the inputs, so a regime is offered before anything is computed.
     */
    public static ConditionContext factsOf(RegimeSpec regime, RulePack pack, EngineInputs inputs) {
        return NodeContext.forRun(pack, regime, inputs).conditions().having(Map.of(),
                inputs.capitalGains().intradayTrades().isEmpty() ? Set.of() : Set.of(HeadCode.BUSINESS_OR_PROFESSION));
    }

    private static void requireEarlierOptionsFit(RulePack pack, EngineInputs inputs) {
        inputs.ledgers().regimeOptionsExercised().forEach((code, option) -> {
            RegimeSpec regime = pack.regimes().get(code);
            if (regime == null || regime.election().kind() != ElectionKind.OPT_OUT) {
                throw new IllegalArgumentException(code + " is not a regime chosen by opting out in " + inputs.taxYear().label()
                        + ", so no earlier choice of it can be entered");
            }
            if (option.lastActedFor().startYear() >= inputs.taxYear().startYear()) {
                throw new IllegalArgumentException("An earlier choice of " + code + " is entered for " + option.lastActedFor().label()
                        + "; enter only years before " + inputs.taxYear().label());
            }
        });
    }

    private static RegimeOffer offer(RegimeSpec regime, RulePack pack, EngineInputs inputs) {
        PersonType personType = inputs.assessee().type();
        TaxYearId year = inputs.taxYear();
        if (!regime.appliesTo().contains(personType)) {
            return new RegimeOffer.Barred(regime.code(), regime.code() + " applies to " + regime.appliesTo()
                    + ", not to " + personType);
        }
        if (!regime.lifecycle().applicable(year)) {
            return new RegimeOffer.Barred(regime.code(), regime.code() + " is not in force in " + year.label());
        }
        ConditionContext ctx = factsOf(regime, pack, inputs);
        Optional<String> spent = barredByWithdrawal(regime, pack, inputs);
        if (spent.isPresent()) {
            return new RegimeOffer.Barred(regime.code(), spent.get());
        }
        if (!regime.lifecycle().openToNewEntrants(year)
                && inputs.elections().stateOf(regime.code()) != ElectionState.IN_EFFECT) {
            return new RegimeOffer.Barred(regime.code(), regime.code() + " is closed to new entrants in "
                    + year.label() + ", and the assessee had not elected it");
        }
        for (ConditionSetId id : regime.eligibility()) {
            ConditionSet set = Optional.ofNullable(pack.conditionSets().get(id)).orElseThrow(() ->
                    new IllegalArgumentException(regime.code() + " names the eligibility set " + id
                            + ", which the pack does not hold"));
            Optional<Condition> unmet = set.firstUnmet(ctx);
            if (unmet.isPresent()) {
                return new RegimeOffer.Barred(regime.code(), regime.code() + " requires " + set.displayName()
                        + " (" + set.basis() + "): " + unmet.get().describe() + " does not hold");
            }
        }
        Optional<String> late = barredByDeadline(regime, pack, inputs);
        if (late.isPresent()) {
            return new RegimeOffer.Barred(regime.code(), late.get());
        }
        return open(regime, ctx, inputs);
    }

    /** A regime nothing bars: free each year, continuing from an earlier choice, or a choice that will bind later years. */
    private static RegimeOffer open(RegimeSpec regime, ConditionContext ctx, EngineInputs inputs) {
        BindingSpec binding = regime.election().binding();
        if (!binding.appliesTo(ctx) || !binding.bindsSubsequentYears()) {
            return new RegimeOffer.Available(regime, false, false);
        }
        if (binding.firstReturnOnly() || binding.isIrrevocable()) {
            throw new IllegalArgumentException(regime.code() + " can be chosen only in a first return or never withdrawn, which is"
                    + " not computed here");
        }
        Optional<ExercisedRegimeOption> exercised = Optional.ofNullable(inputs.ledgers().regimeOptionsExercised().get(regime.code()));
        if (continues(regime, ctx, inputs)) {
            return new RegimeOffer.Continuing(regime, exercised.orElseThrow().chosenFor());
        }
        return new RegimeOffer.Available(regime, true, exercised.isEmpty()
                && inputs.elections().stateOf(regime.code()) == ElectionState.IN_EFFECT);
    }
}
