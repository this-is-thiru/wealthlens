package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.PlannedStep;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftRefusal;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EngineRecordsJson;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps what the person decides about a draft's plan, and the plan they follow (W-944, W-945). */
@Service
@Transactional
@RequiredArgsConstructor
public class PlanFollowingService {

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxOptimiser taxOptimiser;
    private final PlanReader planReader;
    private final PlanDecisionRepository decisionRepository;
    private final FollowedPlanRepository followedPlanRepository;
    private final Clock clock;

    /**
     * Records the decision, the last one on a step standing. The first on a draft that follows no plan yet also keeps the plan as it was
     * before it.
     *
     * @throws IllegalArgumentException if the draft is not this account's, can no longer change or is not ready to compute, or its plan
     *     offers no such step
     */
    public void decide(String email, String draftId, PlanDecisionRequest request) {
        DraftService.OwnedDraft owned = open(email, draftId);
        PlannedStep step = new PlannedStep(request.kind(), request.code());
        List<PlanDecision> decided = decisionRepository.findByDraftIdOrderByDecidedAtAscIdAsc(draftId);
        EngineInputs inputs = inputs(email, owned);
        Optional<PlanDecision> earlier = decided.stream().filter(decision -> decision.step().equals(step)).findFirst();
        if (earlier.isEmpty() && taxOptimiser.planYear(inputs, PlanDecision.turnedDown(decided)).steps().stream()
                .noneMatch(offered -> offered.planned().equals(step))) {
            throw DraftRefusal.of(DraftRefusal.Reason.STEP_NOT_IN_PLAN, "This draft's plan offers no such step");
        }
        if (followedPlanRepository.findByDraftId(draftId).isEmpty()) {
            keep(owned, inputs, decided);
        }
        PlanDecision decision = earlier.orElseGet(() -> newDecision(draftId, step));
        decision.setDecision(request.decision());
        decision.setDecidedAt(nowUtc());
        decisionRepository.save(decision);
    }

    /**
     * Forgets a decision, so the step stands in the plan as any other.
     *
     * @throws IllegalArgumentException if the draft is not this account's or can no longer change, or has no such decision
     */
    public void undo(String email, String draftId, String decisionId) {
        open(email, draftId);
        decisionRepository.delete(decisionRepository.findByIdAndDraftId(decisionId, draftId)
                .orElseThrow(() -> DraftRefusal.of(DraftRefusal.Reason.NO_SUCH_DECISION, "This draft holds no such decision")));
    }

    /**
     * Keeps the plan as it is now as the one followed, in place of any before.
     *
     * @throws IllegalArgumentException if the draft is not this account's, can no longer change or is not ready to compute
     */
    public void follow(String email, String draftId) {
        DraftService.OwnedDraft owned = open(email, draftId);
        keep(owned, inputs(email, owned), decisionRepository.findByDraftIdOrderByDecidedAtAscIdAsc(draftId));
    }

    /** The draft, held until this transaction ends, so two requests at once are taken one after the other. */
    private DraftService.OwnedDraft open(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraftHeld(email, draftId);
        if (!owned.draft().getStatus().isEditable()) {
            throw DraftRefusal.of(DraftRefusal.Reason.PLAN_CLOSED, DraftPlanService.CLOSED);
        }
        return owned;
    }

    private EngineInputs inputs(String email, DraftService.OwnedDraft owned) {
        return assembler.assembleAsItStands(email, owned, LocalDate.now(clock)).inputs();
    }

    private void keep(DraftService.OwnedDraft owned, EngineInputs inputs, List<PlanDecision> decided) {
        FilingDraft draft = owned.draft();
        Set<PlannedStep> turnedDown = PlanDecision.turnedDown(decided);
        KeptPlan plan = planReader.kept(taxOptimiser.bestTogether(inputs, turnedDown), turnedDown,
                planReader.reading(inputs, PlanReader.housesOf(owned)));
        FollowedPlan followed = followedPlanRepository.findByDraftId(draft.getId()).orElseGet(() -> newFollowed(draft.getId()));
        followed.setRevision(draft.getCurrentRevision());
        followed.setKeptAt(nowUtc());
        followed.setPlanJson(EngineRecordsJson.text(plan));
        followed.setInputsJson(EngineRecordsJson.text(inputs));
        followedPlanRepository.save(followed);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private static PlanDecision newDecision(String draftId, PlannedStep step) {
        PlanDecision decision = new PlanDecision();
        decision.setId(UUID.randomUUID().toString());
        decision.setNewlyCreated(true);
        decision.setDraftId(draftId);
        decision.setStepKind(step.kind());
        decision.setStepCode(step.code());
        return decision;
    }

    private static FollowedPlan newFollowed(String draftId) {
        FollowedPlan followed = new FollowedPlan();
        followed.setId(UUID.randomUUID().toString());
        followed.setNewlyCreated(true);
        followed.setDraftId(draftId);
        return followed;
    }
}
