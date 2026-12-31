package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges.Cause;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges.Kind;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges.SetChange;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EngineRecordsJson;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compares a draft's plan with the one the person follows (W-945). What the followed plan was worked out from is kept, so each cause is
 * swapped in by itself, in {@link Kind}'s order, and the plan worked out again: the causes add up to the whole change.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftPlanChangesService {

    static final String NOTHING_KEPT = "No plan is kept yet: mark a step, or keep the plan, and later changes are shown against it";
    static final String NOTHING_CHANGED = "Your plan is the same as when you kept it";
    static final String CAUSE_NOT_KNOWN = "What the kept plan was worked out from can no longer be compared cause by cause; keep the plan again"
            + " to follow it from here";

    static final Map<Kind, String> SAYS = Map.of(
            Kind.TAX_RULES, "The tax rules changed, or how the app works them out",
            Kind.TRADES, "Your trades changed",
            Kind.PROFILE, "Your profile, your family or an earlier year's choice changed",
            Kind.ENTRIES, "Your entries changed",
            Kind.DECISIONS, "You decided otherwise about a step",
            Kind.DAYS_PASSED, "Days have passed");

    /** Stated with every comparison beyond what every computation states. */
    private static final List<String> NOT_INCLUDED = List.of(
            "Two causes that act together count under the later one, in the order they are listed",
            "A step's own saving alone is not compared, only the steps that work best together");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxOptimiser taxOptimiser;
    private final PlanReader planReader;
    private final PlanDecisionRepository decisionRepository;
    private final FollowedPlanRepository followedPlanRepository;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, is not ready to compute, or its year is not worked out
     */
    public DraftPlanChanges changes(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        int revision = owned.draft().getCurrentRevision();
        Optional<FollowedPlan> followed = followedPlanRepository.findByDraftId(draftId);
        if (!owned.draft().getStatus().isEditable() || followed.isEmpty()) {
            return new DraftPlanChanges(today, revision, followed.map(DraftPlanChangesService::kept), Optional.empty(), Optional.empty(),
                    List.of(), Optional.of(followed.isEmpty() ? NOTHING_KEPT : DraftPlanService.CLOSED), notIncluded());
        }
        Now now = new Now(assembler.assembleAsItStands(email, owned, today),
                PlanDecision.turnedDown(decisionRepository.findByDraftIdOrderByDecidedAtAscIdAsc(draftId)), PlanReader.housesOf(owned));
        KeptPlan nowPlan = plan(now.assembled().inputs(), now.turnedDown(), now.houses());
        Optional<KeptPlan> then = EngineRecordsJson.read(followed.get().getPlanJson(), KeptPlan.class);
        Optional<List<Cause>> causes = then.flatMap(plan -> EngineRecordsJson.read(followed.get().getInputsJson(), EngineInputs.class)
                .flatMap(inputs -> causes(plan, inputs, now, nowPlan)));
        return new DraftPlanChanges(today, revision, followed.map(DraftPlanChangesService::kept),
                then.map(plan -> compared(withoutMoney(plan), withoutMoney(nowPlan))),
                then.map(plan -> compared(withMoney(plan), withMoney(nowPlan))), causes.orElse(List.of()), says(causes), notIncluded());
    }

    private static Optional<String> says(Optional<List<Cause>> causes) {
        if (causes.isEmpty()) {
            return Optional.of(CAUSE_NOT_KNOWN);
        }
        return causes.get().isEmpty() ? Optional.of(NOTHING_CHANGED) : Optional.empty();
    }

    /** The draft as it is, and the steps turned down. */
    private record Now(EngineInputsAssembler.Assembled assembled, Set<PlannedStep> turnedDown, List<DraftElectionComparison.House> houses) {
    }

    /** One point between the plan followed and today's: the inputs, the steps turned down and the houses, once {@code cause} is swapped in. */
    private record Stage(Kind cause, EngineInputs inputs, Set<PlannedStep> turnedDown, List<DraftElectionComparison.House> houses) {

        private boolean readsAs(Stage other) {
            return inputs.equals(other.inputs) && turnedDown.equals(other.turnedDown);
        }
    }

    /** Empty where a mix of then and now is no year the engine takes, such as entries that name a family member since removed. */
    private Optional<List<Cause>> causes(KeptPlan then, EngineInputs thenInputs, Now now, KeptPlan nowPlan) {
        List<Cause> causes = new ArrayList<>();
        EngineInputs nowInputs = now.assembled().inputs();
        List<Stage> stages = stages(then, thenInputs, now);
        try {
            KeptPlan before = then;
            for (int i = 0; i < stages.size(); i++) {
                Stage stage = stages.get(i);
                if (i > 0 && stage.readsAs(stages.get(i - 1))) {
                    continue;
                }
                KeptPlan after = i == stages.size() - 1 ? nowPlan : plan(stage.inputs(), stage.turnedDown(), stage.houses());
                List<String> entries = stage.cause() == Kind.ENTRIES ? EngineRecordsJson.changedEntries(thenInputs, nowInputs) : List.of();
                cause(stage.cause(), entries, before, after).ifPresent(causes::add);
                before = after;
            }
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
        return Optional.of(causes);
    }

    private List<Stage> stages(KeptPlan then, EngineInputs was, Now now) {
        EngineInputs is = now.assembled().inputs();
        CapitalGainsInput trades = isSameTrades(was.capitalGains(), is.capitalGains()) ? was.capitalGains() : is.capitalGains();
        EngineInputs traded = asItStands(now, new EngineInputs(is.taxYear(), was.regime(), was.temporal(), was.entered(), was.assessee(),
                was.family(), was.ledgers(), was.elections(), trades, was.filing()), was);
        EngineInputs profiled = asItStands(now, new EngineInputs(is.taxYear(), was.regime(), was.temporal(), was.entered(), is.assessee(),
                is.family(), was.ledgers(), is.elections(), trades, was.filing()), traded);
        EngineInputs entered = asItStands(now, new EngineInputs(is.taxYear(), was.regime(), was.temporal(), is.entered(), is.assessee(),
                is.family(), is.ledgers(), is.elections(), trades, is.filing()), profiled);
        EngineInputs passed = asItStands(now, new EngineInputs(is.taxYear(), was.regime(), is.temporal(), is.entered(), is.assessee(),
                is.family(), is.ledgers(), is.elections(), trades, is.filing()), entered);
        return List.of(new Stage(Kind.TAX_RULES, was, then.turnedDown(), then.houses()),
                new Stage(Kind.TRADES, traded, then.turnedDown(), then.houses()),
                new Stage(Kind.PROFILE, profiled, then.turnedDown(), then.houses()),
                new Stage(Kind.ENTRIES, entered, then.turnedDown(), now.houses()),
                new Stage(Kind.DECISIONS, entered, now.turnedDown(), now.houses()),
                new Stage(Kind.DAYS_PASSED, passed, now.turnedDown(), now.houses()));
    }

    /** {@code mixed} in the regime it stands on, which its trades and entries can move; {@code before} where the two differ in nothing else. */
    private EngineInputs asItStands(Now now, EngineInputs mixed, EngineInputs before) {
        return mixed.under(before.regime()).equals(before) ? before : assembler.asItStands(now.assembled().with(mixed)).inputs();
    }

    /** Read at another time, the same trades are the same: when they were read, and by which run, is no difference. */
    private static boolean isSameTrades(CapitalGainsInput was, CapitalGainsInput is) {
        return new CapitalGainsInput(is.buckets(), was.asOf(), was.portfolioComputationRef(), is.valuationsByBucket(), is.giftsMade(),
                is.intradayTrades()).equals(was);
    }

    private KeptPlan plan(EngineInputs inputs, Set<PlannedStep> turnedDown, List<DraftElectionComparison.House> houses) {
        return planReader.kept(taxOptimiser.bestTogether(inputs, turnedDown), turnedDown, planReader.reading(inputs, houses));
    }

    private static Optional<Cause> cause(Kind kind, List<String> entries, KeptPlan before, KeptPlan after) {
        SetChange without = compared(withoutMoney(before), withoutMoney(after));
        SetChange with = compared(withMoney(before), withMoney(after));
        Cause cause = new Cause(kind, SAYS.get(kind), entries, after.today().bill().minus(before.today().bill()),
                without.billNow().minus(without.billThen()), with.billNow().minus(with.billThen()), without.steps(), with.steps());
        boolean moved = !cause.asItStands().equals(Money.ZERO) || !cause.withoutMoney().equals(Money.ZERO)
                || !cause.withMoney().equals(Money.ZERO) || !cause.steps().isEmpty() || !cause.stepsWithMoney().isEmpty();
        return moved ? Optional.of(cause) : Optional.empty();
    }

    private static PlanDifferences.Side withoutMoney(KeptPlan plan) {
        return new PlanDifferences.Side(plan.today(), plan.withoutMoney());
    }

    /** Where putting money aside saves nothing more, the best is the set that puts none aside. */
    private static PlanDifferences.Side withMoney(KeptPlan plan) {
        return new PlanDifferences.Side(plan.today(), plan.withMoney().or(plan::withoutMoney));
    }

    private static SetChange compared(PlanDifferences.Side then, PlanDifferences.Side now) {
        return new SetChange(then.bill(), now.bill(), then.set(), now.set(), PlanDifferences.between(then, now));
    }

    private static DraftPlanChanges.Kept kept(FollowedPlan followed) {
        return new DraftPlanChanges.Kept(followed.getKeptAt(), followed.getRevision());
    }

    private static List<String> notIncluded() {
        return Stream.concat(NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList();
    }
}
