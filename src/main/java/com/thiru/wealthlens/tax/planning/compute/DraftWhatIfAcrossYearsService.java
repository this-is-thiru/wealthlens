package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.NextYear;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftConflictException;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** Works out a change that is only tried over a draft's year and the next (W-966). */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftWhatIfAcrossYearsService {

    static final List<String> NOT_INCLUDED = List.of(
            "Next year's pay, homes, loans and payments are taken to be the same as this year's, except where you entered otherwise",
            "No shares or funds are taken to be sold next year",
            "A capital loss left this year is used next year only where this year's return is filed in time; a loss left from a house or a"
                    + " business is not taken into next year");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final DraftComputationService computationService;
    private final SaleYearReader reader;
    private final NextYear nextYear;
    private final TaxLaw taxLaw;
    private final Clock clock;

    /**
     * @param expectedRevision the revision the change was made against
     * @throws DraftConflictException if the draft has moved on from that revision
     * @throws IllegalArgumentException if the draft is not this account's, a save would refuse a patch, a patch for next year changes more
     *     than what is entered, either side is not ready to compute, or the taxpayer has died
     */
    public DraftWhatIfAcrossYears whatIf(String email, String draftId, int expectedRevision, DraftWhatIfAcrossYearsRequest request) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        DraftService.OwnedDraft changed = draftService.ownedDraftAfter(email, draftId, expectedRevision, request.change());
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        TaxYearId next = NextYear.after(year);
        EngineInputsAssembler.Assembled assembled = assembler.assemble(email, owned, taxLaw.defaultRegime(year), LocalDate.now(clock));
        SaleAcrossYears.BothYears before = bothYears(assembled, owned, next, request.nextYearWithout());
        EngineInputsAssembler.Assembled revised = assembled.with(changed.inputs());
        SaleAcrossYears.BothYears after = bothYears(revised, changed, next, request.nextYearWith());
        DraftWhatIf.Change inThisYear = DraftWhatIf.Change.between(before.thisYear(), after.thisYear());
        DraftWhatIf.Change inNextYear = DraftWhatIf.Change.between(before.nextYear(), after.nextYear());
        boolean estimated = nextYear.isEstimated(next);
        boolean coarse = !changed.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        return new DraftWhatIfAcrossYears(expectedRevision, next.label(), estimated, before, after, inThisYear, inNextYear,
                inThisYear.plus(inNextYear), nextYear.heldOnce(revised.inputs()), coarse,
                coarse ? Optional.of(computationService.coarseSentence(year)) : Optional.empty(),
                Stream.of(estimated ? List.of(SaleAcrossYearsService.ESTIMATED) : List.<String>of(), NOT_INCLUDED,
                        DraftComputationService.WHAT_IF_NOT_INCLUDED, DraftComputationService.NOT_INCLUDED).flatMap(List::stream).toList());
    }

    private SaleAcrossYears.BothYears bothYears(EngineInputsAssembler.Assembled thisYear, DraftService.OwnedDraft draft, TaxYearId next,
            List<JsonNode> differences) {
        EngineInputsAssembler.Assembled sameAgain = reader.nextYear(thisYear,
                CapitalGainsInput.none(next.startsOn().atStartOfDay(ZoneOffset.UTC).toInstant(), "no-sale-next-year"));
        return SaleAcrossYears.BothYears.of(computationService.side(thisYear), reader.nextYearSide(
                sameAgain.with(draftService.enteredAfter(draft, sameAgain.inputs().entered(), differences))));
    }
}
