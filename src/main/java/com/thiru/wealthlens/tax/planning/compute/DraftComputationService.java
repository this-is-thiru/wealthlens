package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.AllocationSpace;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.ElectionComparison;
import com.thiru.wealthlens.tax.engine.api.ItrFormChoice;
import com.thiru.wealthlens.tax.engine.api.Optimisation;
import com.thiru.wealthlens.tax.engine.api.RegimeComparison;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import com.thiru.wealthlens.tax.planning.workspace.DraftConflictException;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftRefusal;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Computes a draft and keeps what was shown, by receipt (W-104, W-107, W-109; D-442). */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftComputationService {

    /**
     * Stated with every figure until each is built (D-442, D-445, D-446): W-089a, the pin in {@code DR 11} F4.1,
     * a dividend without its received date (W-112a relieves only dated ones), and what no draft can state (interest on an
     * excess refund, W-112b; an Assessing Officer's order; the fees for a revised return or a report).
     */
    private static final String COARSE = "COARSE";

    static final List<String> NOT_INCLUDED = List.of(
            "Relief for salary received in arrears or in advance",
            "Relief from interest for deferring advance tax on a dividend entered without the date it was received",
            "Interest charged on a refund later found not to be due, which only a regular assessment decides",
            "Advance tax or interest under an Assessing Officer's order",
            "Fees for a late revised return, a late audit report or a late accountant's report",
            "Capital gains are read from the portfolio as it stands now, not pinned to this draft");

    /** Stated beside {@link #NOT_INCLUDED} while a figure is coarse (W-122b C3a, C4a; D-720; W-324 C4a). */
    static final List<String> BAND_NOT_INCLUDED = List.of(
            "Income not yet entered is outside the band: it would raise the tax above it",
            "The band narrows as steps are answered in order; entering income while pay structure, rent or investments are"
                    + " still open can widen it");

    static final String INTEREST_LEFT_OUT = "Interest for paying tax late and fees for filing late are left out; more tax with no more"
            + " deducted can add interest";

    /** Stated beside {@link #NOT_INCLUDED} with a change that is only tried (W-939). */
    static final List<String> WHAT_IF_NOT_INCLUDED = List.of(
            "The tax your employer deducts stays as entered; a change in pay would change it",
            INTEREST_LEFT_OUT,
            "Shares and funds stay as recorded in the portfolio; a sale is tried on its own");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final TaxOptimiser taxOptimiser;
    private final DraftService draftService;
    private final DraftComputationRepository repository;
    private final Clock clock;
    private final TaxAccessLog taxAccessLog;
    private final OptimiserSettings optimiserSettings;
    private final HrSupportTable hrSupportTable;
    private final FamilyMemberRepository familyMemberRepository;
    private final TaxProfileService taxProfileService;
    private final CapitalGainsAdapter capitalGainsAdapter;

    /** Computes the draft under {@code regimeCode} and stores the result. */
    public DraftComputationView compute(String email, String draftId, String regimeCode) {
        if (regimeCode == null || regimeCode.isBlank()) {
            throw DraftRefusal.of(DraftRefusal.Reason.REGIME_MISSING, "A computation needs a regime");
        }
        return computeAndStore(email, draftId, assembler.assemble(email, draftId, new RegimeCode(regimeCode), LocalDate.now(clock)));
    }

    /**
     * Computes and stores the draft under every regime its year compares, the default first, from one read of the draft and
     * its trades (W-697).
     */
    public List<DraftComputationView> computeEachRegime(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        RegimeCode standard = taxLaw.defaultRegime(TaxYearId.of(owned.draft().getTaxYearStart()));
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, owned, standard, LocalDate.now(clock));
        RegimeComparison comparison = taxCalculator.compareRegimes(assembled.inputs());
        return Stream.concat(Stream.of(comparison.chosen()), comparison.priced().stream().map(RegimeComparison.Priced::regime))
                .distinct()
                .map(regime -> computeAndStore(email, draftId, assembled.under(new RegimeCode(regime))))
                .toList();
    }

    private DraftComputationView computeAndStore(String email, String draftId, EngineInputsAssembler.Assembled assembled) {
        requireStillOpen(assembled);
        ComputedTax tax = taxCalculator.compute(assembled.inputs());
        Set<OnboardingStep> answered = DraftInputs.of(assembled.draft()).onboarding().answered();
        Optional<Band> band = band(assembled.inputs(), tax, answered);
        DraftComputationView view = new DraftComputationView(tax, draftId, assembled.draft().getCurrentRevision(),
                assembled.capitalGainsIncluded(), Optional.of(band.isPresent()), band, band.isPresent()
                        ? Stream.concat(NOT_INCLUDED.stream(), BAND_NOT_INCLUDED.stream()).toList() : NOT_INCLUDED);
        DraftComputation stored = new DraftComputation();
        stored.setId(UUID.randomUUID().toString());
        stored.setNewlyCreated(true);
        stored.setReceipt(tax.provenance().receipt());
        stored.setEmail(email);
        stored.setDraftId(draftId);
        stored.setRevision(view.revision());
        stored.setComputedAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        stored.setResultJson(MAPPER.writeValueAsString(view));
        stored.setLawAndExec(tax.provenance().lawAndExec());
        stored.setRuleChecksums(taxLaw.ruleChecksums(TaxYearId.of(assembled.draft().getTaxYearStart()), rulesRead(tax)));
        repository.save(stored);
        draftService.clearStaleness(draftId);
        return view;
    }

    /**
     * The band while any step is open, empty once all five are answered (W-122b C3a, C5a); separate from
     * {@link #compute} so it is tested on the engine alone.
     */
    Optional<Band> band(EngineInputs inputs, ComputedTax tax, Set<OnboardingStep> answered) {
        if (answered.containsAll(EnumSet.allOf(OnboardingStep.class))) {
            return Optional.empty();
        }
        return Optional.of(new Band(tax.figures().bill(), taxOptimiser.billWithRoomsFilled(inputs,
                DraftOnboardingService.openFamilies(answered)), coarseSentence(inputs.taxYear())));
    }

    String coarseSentence(TaxYearId year) {
        String says = taxLaw.computationSentences(year).get(COARSE);
        if (says == null) {
            throw new IllegalStateException("The year's content has no computation." + COARSE);
        }
        return says;
    }

    private static Set<String> rulesRead(ComputedTax tax) {
        return tax.workings().trace().stream().map(ComputedTax.Step::rule).filter(rule -> rule != null && !rule.isBlank())
                .collect(Collectors.toSet());
    }

    /** Every regime priced on the draft, labelled coarse while a step is open; the draft is unchanged and nothing is stored. */
    @Transactional(readOnly = true)
    public DraftRegimeComparison compare(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        RegimeComparison comparison = taxCalculator.compareRegimes(
                assembler.assemble(email, owned, taxLaw.defaultRegime(year), LocalDate.now(clock)).inputs());
        boolean coarse = !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new DraftRegimeComparison(comparison.chosen(), comparison.mode(), comparison.priced(), comparison.standings(), coarse,
                coarse ? Optional.of(coarseSentence(year)) : Optional.empty());
    }

    /**
     * The draft's tax before and after {@code patch}, on each side under the regime it stands on and the one that costs least (W-939);
     * the draft is unchanged and nothing is stored.
     *
     * @param expectedRevision the revision the change was made against
     * @param patch the change, as a save of the draft takes it
     * @throws DraftConflictException if the draft has moved on from that revision
     * @throws IllegalArgumentException if the draft is not this account's, a save would refuse the patch, or either side is not ready to
     *     compute
     */
    @Transactional(readOnly = true)
    public DraftWhatIf whatIf(String email, String draftId, int expectedRevision, JsonNode patch) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        DraftService.OwnedDraft changed = draftService.ownedDraftAfter(email, draftId, expectedRevision, patch);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, owned, taxLaw.defaultRegime(year), LocalDate.now(clock));
        DraftWhatIf.Side before = side(assembled);
        DraftWhatIf.Side after = side(assembled.with(changed.inputs()));
        boolean coarse = !changed.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new DraftWhatIf(expectedRevision, before, after, DraftWhatIf.Change.between(before, after), coarse,
                coarse ? Optional.of(coarseSentence(year)) : Optional.empty(),
                Stream.concat(WHAT_IF_NOT_INCLUDED.stream(), NOT_INCLUDED.stream()).toList());
    }

    DraftWhatIf.Side side(EngineInputsAssembler.Assembled assembled) {
        RegimeComparison comparison = taxCalculator.compareRegimes(assembled.inputs());
        DraftWhatIf.RegimeFigures asItStands = figures(assembler.asItStands(assembled).inputs());
        DraftWhatIf.RegimeFigures cheapest = asItStands.regime().equals(comparison.chosen()) ? asItStands
                : figures(assembled.inputs().under(new RegimeCode(comparison.chosen())));
        return new DraftWhatIf.Side(asItStands, cheapest, comparison.priced());
    }

    private DraftWhatIf.RegimeFigures figures(EngineInputs inputs) {
        ComputedTax.Figures figures = taxCalculator.compute(inputs).figures();
        String regime = inputs.regime().value();
        return new DraftWhatIf.RegimeFigures(regime, taxLaw.regimeName(inputs.taxYear(), regime), figures.totalIncome(), figures.bill());
    }

    /**
     * The regime, the houses and the set-off order priced together on the draft, labelled coarse while a step is open
     * (W-394); the draft is unchanged and nothing is stored.
     */
    @Transactional(readOnly = true)
    public DraftElectionComparison compareElections(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        ElectionComparison comparison = taxCalculator.compareElections(
                assembler.assemble(email, owned, taxLaw.defaultRegime(year), LocalDate.now(clock)).inputs());
        boolean coarse = !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new DraftElectionComparison(comparison.elections().stream()
                .map(resolved -> DraftElectionComparison.Resolved.of(resolved, owned.entryIds())).toList(), comparison.standings(), coarse,
                coarse ? Optional.of(coarseSentence(year)) : Optional.empty());
    }

    /**
     * The form the draft's return of {@code returnKind} is furnished in under {@code regimeCode}, with every form's
     * verdict (W-091, D-653 C2a); the draft is unchanged and nothing is stored.
     *
     * @throws IllegalArgumentException if either is missing, the draft is not this account's, or no form of the year
     *     serves the kind
     */
    @Transactional(readOnly = true)
    public DraftItrForm chooseForm(String email, String draftId, String regimeCode, String returnKind) {
        if (regimeCode == null || regimeCode.isBlank()) {
            throw DraftRefusal.of(DraftRefusal.Reason.REGIME_MISSING, "A form choice needs a regime, since total income depends on it");
        }
        if (returnKind == null || returnKind.isBlank()) {
            throw new BadRequestException("A form choice needs a returnKind, the provision the return is furnished under,"
                    + " such as S263_1");
        }
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, draftId, new RegimeCode(regimeCode),
                LocalDate.now(clock));
        requireStillOpen(assembled);
        ItrFormChoice choice = taxCalculator.chooseForm(assembled.inputs(), new ReturnKind(returnKind));
        String profileId = assembled.draft().getProfileId();
        List<FamilyMember> family = choice.incomeOfOthers().isEmpty() ? List.of()
                : familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(profileId);
        Optional<TradeHolder> holder = assembled.capitalGainsIncluded()
                ? taxProfileService.owned(email, profileId).tradeHolder() : Optional.empty();
        return DraftItrForm.of(choice, family, holder.map(TradeHolder::accountHolderId),
                holder.map(trades -> capitalGainsAdapter.giftedSalesFor(email, trades, assembled.inputs().taxYear())).orElseGet(List::of));
    }

    /** Refuses a regime a late return can no longer choose, unless the person says they filed on it (W-626). */
    private void requireStillOpen(EngineInputsAssembler.Assembled assembled) {
        if (!assembled.inputs().regime().value().equals(assembled.draft().getRegimeElection())) {
            taxLaw.choiceMissed(assembled.inputs()).ifPresent(reason -> {
                throw DraftRefusal.chosenTooLate(reason);
            });
        }
    }

    /**
     * The split of the draft's movable pay that leaves the least tax, the regime chosen on each (W-238b); the draft is
     * unchanged and nothing is stored. Each move carries how likely the employer is to agree to it (W-238f).
     *
     * @throws IllegalArgumentException if the draft is not this account's, the request asks for more breadth than the
     *     setting, or the request does not fit the draft or the year's pack
     */
    @Transactional(readOnly = true)
    public DraftOptimisation optimise(String email, String draftId, DraftOptimisationRequest request) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        int year = owned.draft().getTaxYearStart();
        int breadth = optimiserSettings.breadthFor(request.verificationBreadth());
        RegimeCode regime = taxLaw.defaultRegime(TaxYearId.of(year));
        Optimisation optimisation = taxOptimiser.optimise(new AllocationSpace(
                assembler.assemble(email, owned, regime, LocalDate.now(clock)).inputs(), request.moves(),
                request.residualCode(), request.cashFloorRupees(), breadth,
                request.providentFundTerms()));
        return DraftOptimisation.of(optimisation, hrSupportTable, taxLaw.payNames(TaxYearId.of(year)));
    }

    /**
     * A page of the profile's computations, newest first (one never computed last), the receipt breaking a tie: the receipts a person
     * takes each report by before asking for the profile to be erased (W-123b C1a). Each computation on the page is recorded as read,
     * and only those (W-358c3b, D-861), which is why this is not read-only.
     *
     * @throws BadRequestException if the profile is not this account's, or is held for erasure
     */
    @Transactional
    public Page<ComputationListing> computations(String email, String profileId, Pageable pageable) {
        Map<String, FilingDraft> drafts = draftService.profileDrafts(email, profileId).stream()
                .collect(Collectors.toMap(FilingDraft::getId, Function.identity()));
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "computedAt").and(Sort.by("receipt")));
        return repository.findByDraftIdIn(drafts.keySet(), newestFirst)
                .map(stored -> listing(email, stored, drafts.get(stored.getDraftId())));
    }

    private ComputationListing listing(String email, DraftComputation stored, FilingDraft draft) {
        ComputedTax tax = MAPPER.readValue(stored.getResultJson(), DraftComputationView.class).tax();
        taxAccessLog.record(email, ReadSubject.COMPUTATION, stored.getReceipt());
        return new ComputationListing(stored.getReceipt(), tax.provenance().taxYear(), draft.getLabel(), stored.getRevision(),
                tax.provenance().regime(), tax.figures().bill(), tax.figures().finalAmount(), Optional.ofNullable(stored.getComputedAt()));
    }

    /**
     * What a receipt showed.
     *
     * @throws BadRequestException if this account holds no such receipt, or its profile is held for erasure
     */
    public DraftComputationView byReceipt(String email, String receipt) {
        DraftComputation stored = repository.findByReceiptAndEmail(receipt, email)
                .orElseThrow(() -> DraftRefusal.of(DraftRefusal.Reason.NO_SUCH_COMPUTATION, "This account holds no such receipt"));
        draftService.ownedDraft(email, stored.getDraftId());
        taxAccessLog.record(email, ReadSubject.COMPUTATION, receipt);
        return MAPPER.readValue(stored.getResultJson(), DraftComputationView.class);
    }
}
