package com.thiru.wealthlens.tax.planning.compute.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.compute.CapitalGainsView;
import com.thiru.wealthlens.tax.planning.compute.CapitalGainsViewService;
import com.thiru.wealthlens.tax.planning.compute.ComputationListing;
import com.thiru.wealthlens.tax.planning.compute.ComputationReportService;
import com.thiru.wealthlens.tax.planning.compute.DepartmentFigures;
import com.thiru.wealthlens.tax.planning.compute.DepartmentFiguresService;
import com.thiru.wealthlens.tax.planning.compute.DraftCalendar;
import com.thiru.wealthlens.tax.planning.compute.DraftCalendarService;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrityService;
import com.thiru.wealthlens.tax.planning.compute.DraftClaims;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimsService;
import com.thiru.wealthlens.tax.planning.compute.DraftCompleteness;
import com.thiru.wealthlens.tax.planning.compute.DraftCompletenessService;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationService;
import com.thiru.wealthlens.tax.planning.compute.DraftComputationView;
import com.thiru.wealthlens.tax.planning.compute.DraftComputeRequest;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklistService;
import com.thiru.wealthlens.tax.planning.compute.DraftElectionComparison;
import com.thiru.wealthlens.tax.planning.compute.DraftFirstFigure;
import com.thiru.wealthlens.tax.planning.compute.DraftFirstFigurePreview;
import com.thiru.wealthlens.tax.planning.compute.DraftFirstFigureRequest;
import com.thiru.wealthlens.tax.planning.compute.DraftFirstFigureService;
import com.thiru.wealthlens.tax.planning.compute.DraftForecast;
import com.thiru.wealthlens.tax.planning.compute.DraftForecastService;
import com.thiru.wealthlens.tax.planning.compute.DraftItrForm;
import com.thiru.wealthlens.tax.planning.compute.DraftOnboarding;
import com.thiru.wealthlens.tax.planning.compute.DraftOnboardingService;
import com.thiru.wealthlens.tax.planning.compute.DraftOptimisation;
import com.thiru.wealthlens.tax.planning.compute.DraftOptimisationRequest;
import com.thiru.wealthlens.tax.planning.compute.DraftPlan;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChanges;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanChangesService;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanQuestion;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanQuestionService;
import com.thiru.wealthlens.tax.planning.compute.DraftPlanService;
import com.thiru.wealthlens.tax.planning.compute.DraftReconciliation;
import com.thiru.wealthlens.tax.planning.compute.DraftReconciliationService;
import com.thiru.wealthlens.tax.planning.compute.DraftRegimeComparison;
import com.thiru.wealthlens.tax.planning.compute.DraftWhatIfAcrossYearsRequest;
import com.thiru.wealthlens.tax.planning.compute.DraftWhatIfAcrossYearsService;
import com.thiru.wealthlens.tax.planning.compute.EmployerEstimate;
import com.thiru.wealthlens.tax.planning.compute.EmployerEstimateService;
import com.thiru.wealthlens.tax.planning.compute.FirstFigurePreview;
import com.thiru.wealthlens.tax.planning.compute.FirstFigurePreviewRequest;
import com.thiru.wealthlens.tax.planning.compute.ItrFormRequest;
import com.thiru.wealthlens.tax.planning.compute.LossSales;
import com.thiru.wealthlens.tax.planning.compute.LossSalesRequest;
import com.thiru.wealthlens.tax.planning.compute.LossSalesService;
import com.thiru.wealthlens.tax.planning.compute.LossesToCarry;
import com.thiru.wealthlens.tax.planning.compute.LossesToCarryService;
import com.thiru.wealthlens.tax.planning.compute.PlanDecisionRequest;
import com.thiru.wealthlens.tax.planning.compute.PlanFollowingService;
import com.thiru.wealthlens.tax.planning.compute.SaleAcrossYears;
import com.thiru.wealthlens.tax.planning.compute.SaleAcrossYearsRequest;
import com.thiru.wealthlens.tax.planning.compute.SaleAcrossYearsService;
import com.thiru.wealthlens.tax.planning.compute.SaleWhatIf;
import com.thiru.wealthlens.tax.planning.compute.SaleWhatIfRequest;
import com.thiru.wealthlens.tax.planning.compute.SaleWhatIfService;
import com.thiru.wealthlens.tax.planning.compute.TdsProjection;
import com.thiru.wealthlens.tax.planning.compute.TdsProjectionService;
import com.thiru.wealthlens.tax.planning.compute.UnitsBeforeTax;
import com.thiru.wealthlens.tax.planning.compute.UnitsBeforeTaxRequest;
import com.thiru.wealthlens.tax.planning.compute.UnitsBeforeTaxService;
import com.thiru.wealthlens.tax.planning.workspace.DraftConflictException;
import com.thiru.wealthlens.tax.planning.workspace.controller.DraftController;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Computing a draft (TS T8). */
@RequiredArgsConstructor
@MeApi
@RestController
public class DraftComputationController {

    private final DraftComputationService service;
    private final CapitalGainsViewService capitalGainsViewService;
    private final DraftForecastService forecastService;
    private final DraftReconciliationService reconciliationService;
    private final DepartmentFiguresService departmentFiguresService;
    private final DraftCalendarService calendarService;
    private final DraftCompletenessService completenessService;
    private final DraftClaimsService claimsService;
    private final DraftClaimIntegrityService claimIntegrityService;
    private final DraftDocumentChecklistService documentChecklistService;
    private final DraftFirstFigureService firstFigureService;
    private final DraftFirstFigurePreview firstFigurePreview;
    private final DraftOnboardingService onboardingService;
    private final ComputationReportService reportService;
    private final EmployerEstimateService employerEstimateService;
    private final TdsProjectionService tdsProjectionService;
    private final SaleWhatIfService saleWhatIfService;
    private final UnitsBeforeTaxService unitsBeforeTaxService;
    private final LossSalesService lossSalesService;
    private final SaleAcrossYearsService saleAcrossYearsService;
    private final DraftWhatIfAcrossYearsService whatIfAcrossYearsService;
    private final LossesToCarryService lossesToCarryService;
    private final DraftPlanService planService;
    private final DraftPlanQuestionService planQuestionService;
    private final PlanFollowingService planFollowingService;
    private final DraftPlanChangesService planChangesService;

    @PostMapping("/drafts/{draftId}/compute")
    public DraftComputationView compute(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody DraftComputeRequest request) {
        return service.compute(email, draftId, request.regime());
    }

    @PostMapping("/profiles/{profileId}/workspaces/{taxYear}/first-figure")
    public DraftFirstFigure firstFigure(@CallerEmail String email, @PathVariable String profileId,
            @PathVariable int taxYear, @Valid @RequestBody DraftFirstFigureRequest request) {
        return firstFigureService.firstFigure(email, profileId, taxYear, request);
    }

    /** The figures {@link #firstFigure} would show, with no draft kept (W-757). */
    @PostMapping("/profiles/{profileId}/workspaces/{taxYear}/first-figure/preview")
    public FirstFigurePreview previewFirstFigure(@CallerEmail String email, @PathVariable String profileId,
            @PathVariable int taxYear, @Valid @RequestBody FirstFigurePreviewRequest request) {
        return firstFigurePreview.of(email, profileId, taxYear, request);
    }

    @PostMapping("/drafts/{draftId}/compare-regimes")
    public DraftRegimeComparison compare(@CallerEmail String email, @PathVariable String draftId) {
        return service.compare(email, draftId);
    }

    /** The tax before and after a change, sent as {@code PATCH /drafts/{draftId}} takes it, with nothing saved (W-939). */
    @PostMapping("/drafts/{draftId}/what-if")
    public ResponseEntity<?> whatIf(@CallerEmail String email, @PathVariable String draftId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch, @Valid @RequestBody JsonNode patch) {
        try {
            return ResponseEntity.ok(service.whatIf(email, draftId, DraftController.revisionIn(ifMatch), patch));
        } catch (DraftConflictException e) {
            return DraftController.conflict(e.conflict());
        }
    }

    /** The tax before and after a sale, now and once its units are long-term, with nothing sold (W-957, W-958). */
    @PostMapping("/drafts/{draftId}/sale-what-if")
    public SaleWhatIf trySale(@CallerEmail String email, @PathVariable String draftId, @Valid @RequestBody SaleWhatIfRequest request) {
        return saleWhatIfService.trySale(email, draftId, request);
    }

    /** How many units of a holding can be sold before the year's tax goes up, with nothing sold (W-959). */
    @PostMapping("/drafts/{draftId}/units-before-tax")
    public UnitsBeforeTax unitsBeforeTax(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody UnitsBeforeTaxRequest request) {
        return unitsBeforeTaxService.unitsBeforeTax(email, draftId, request);
    }

    /** Which loss sales cut the year's tax and which only meet untaxed gains, with nothing sold (W-960). */
    @PostMapping("/drafts/{draftId}/loss-sales")
    public LossSales lossSales(@CallerEmail String email, @PathVariable String draftId, @Valid @RequestBody LossSalesRequest request) {
        return lossSalesService.lossSales(email, draftId, request);
    }

    /** A change tried on this year and the next, over the tax of both, with nothing saved (W-966). */
    @PostMapping("/drafts/{draftId}/what-if-across-years")
    public ResponseEntity<?> whatIfAcrossYears(@CallerEmail String email, @PathVariable String draftId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody DraftWhatIfAcrossYearsRequest request) {
        try {
            return ResponseEntity.ok(whatIfAcrossYearsService.whatIf(email, draftId, DraftController.revisionIn(ifMatch), request));
        } catch (DraftConflictException e) {
            return DraftController.conflict(e.conflict());
        }
    }

    /** One sale made this year or next, over the tax of both, with nothing sold (W-965). */
    @PostMapping("/drafts/{draftId}/sale-across-years")
    public SaleAcrossYears saleAcrossYears(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody SaleAcrossYearsRequest request) {
        return saleAcrossYearsService.trySale(email, draftId, request);
    }

    /** The capital losses the year leaves for later years, and the last year each can be used (W-964). */
    @GetMapping("/drafts/{draftId}/losses-to-carry")
    public LossesToCarry lossesToCarry(@CallerEmail String email, @PathVariable String draftId) {
        return lossesToCarryService.lossesToCarry(email, draftId);
    }

    @PostMapping("/drafts/{draftId}/compare-elections")
    public DraftElectionComparison compareElections(@CallerEmail String email, @PathVariable String draftId) {
        return service.compareElections(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/forecast")
    public DraftForecast forecast(@CallerEmail String email, @PathVariable String draftId) {
        return forecastService.forecast(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/employer-estimate")
    public EmployerEstimate employerEstimate(@CallerEmail String email, @PathVariable String draftId,
            @RequestParam String employmentId, @RequestParam Optional<LocalDate> asOf) {
        return employerEstimateService.estimate(email, draftId, employmentId, asOf);
    }

    @GetMapping("/drafts/{draftId}/tds-projection")
    public TdsProjection tdsProjection(@CallerEmail String email, @PathVariable String draftId,
            @RequestParam String employmentId) {
        return tdsProjectionService.project(email, draftId, employmentId);
    }

    @GetMapping("/drafts/{draftId}/reconciliation")
    public DraftReconciliation reconciliation(@CallerEmail String email, @PathVariable String draftId) {
        return reconciliationService.reconcile(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/department-figures")
    public DepartmentFigures departmentFigures(@CallerEmail String email, @PathVariable String draftId) {
        return departmentFiguresService.figures(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/calendar")
    public DraftCalendar calendar(@CallerEmail String email, @PathVariable String draftId) {
        return calendarService.calendar(email, draftId);
    }

    /** What can still be done about the year, and what works best together (W-940, W-941). */
    @GetMapping("/drafts/{draftId}/plan")
    public DraftPlan plan(@CallerEmail String email, @PathVariable String draftId) {
        return planService.plan(email, draftId);
    }

    /** The one missing fact that could change the plan most (W-942). */
    @GetMapping("/drafts/{draftId}/plan/question")
    public DraftPlanQuestion planQuestion(@CallerEmail String email, @PathVariable String draftId) {
        return planQuestionService.question(email, draftId);
    }

    /** Marks a step of the plan done, turned down or left for later, and answers the plan with it (W-944). */
    @PutMapping("/drafts/{draftId}/plan/decisions")
    public DraftPlan decide(@CallerEmail String email, @PathVariable String draftId, @Valid @RequestBody PlanDecisionRequest request) {
        planFollowingService.decide(email, draftId, request);
        return planService.plan(email, draftId);
    }

    @DeleteMapping("/drafts/{draftId}/plan/decisions/{decisionId}")
    public DraftPlan undoDecision(@CallerEmail String email, @PathVariable String draftId, @PathVariable String decisionId) {
        planFollowingService.undo(email, draftId, decisionId);
        return planService.plan(email, draftId);
    }

    /** Keeps the plan as it is now as the one followed (W-945). */
    @PutMapping("/drafts/{draftId}/plan/followed")
    public DraftPlanChanges follow(@CallerEmail String email, @PathVariable String draftId) {
        planFollowingService.follow(email, draftId);
        return planChangesService.changes(email, draftId);
    }

    /** How the plan differs from the one followed, and what caused it (W-945). */
    @GetMapping("/drafts/{draftId}/plan/changes")
    public DraftPlanChanges planChanges(@CallerEmail String email, @PathVariable String draftId) {
        return planChangesService.changes(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/completeness")
    public DraftCompleteness completeness(@CallerEmail String email, @PathVariable String draftId) {
        return completenessService.completeness(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/onboarding")
    public DraftOnboarding onboarding(@CallerEmail String email, @PathVariable String draftId) {
        return onboardingService.onboarding(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/claims")
    public DraftClaims claims(@CallerEmail String email, @PathVariable String draftId) {
        return claimsService.claims(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/claim-integrity")
    public DraftClaimIntegrity claimIntegrity(@CallerEmail String email, @PathVariable String draftId) {
        return claimIntegrityService.claimIntegrity(email, draftId);
    }

    @GetMapping("/drafts/{draftId}/document-checklist")
    public DraftDocumentChecklist documentChecklist(@CallerEmail String email, @PathVariable String draftId) {
        return documentChecklistService.checklist(email, draftId);
    }

    @PostMapping("/drafts/{draftId}/itr-form")
    public DraftItrForm chooseForm(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody ItrFormRequest request) {
        return service.chooseForm(email, draftId, request.regime(), request.returnKind());
    }

    @PostMapping("/drafts/{draftId}/optimise")
    public DraftOptimisation optimise(@CallerEmail String email, @PathVariable String draftId,
            @Valid @RequestBody DraftOptimisationRequest request) {
        return service.optimise(email, draftId, request);
    }

    @GetMapping("/profiles/{profileId}/capital-gains/{taxYear}")
    public CapitalGainsView capitalGains(@CallerEmail String email, @PathVariable String profileId, @PathVariable int taxYear,
            @RequestParam Optional<LocalDate> asOf) {
        return capitalGainsViewService.view(email, profileId, taxYear, asOf);
    }

    @GetMapping("/computations/{receipt}")
    public DraftComputationView byReceipt(@CallerEmail String email, @PathVariable String receipt) {
        return service.byReceipt(email, receipt);
    }

    /** Every computation of a profile, newest first: the receipts to take each report by before erasure (W-123b C1a). */
    @GetMapping("/profiles/{profileId}/computations")
    public PagedModel<ComputationListing> computations(@CallerEmail String email, @PathVariable String profileId, Pageable pageable) {
        return new PagedModel<>(service.computations(email, profileId, pageable));
    }

    /** The same receipt as a PDF, made on request and kept nowhere (W-123a C4a). */
    @GetMapping("/computations/{receipt}/report")
    public ResponseEntity<byte[]> report(@CallerEmail String email, @PathVariable String receipt) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + receipt + ".pdf\"")
                .body(reportService.report(email, receipt));
    }
}
