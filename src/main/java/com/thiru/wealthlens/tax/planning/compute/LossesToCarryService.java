package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.OnboardingStep;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads what a draft's year leaves of its capital losses, its own and those brought into it (W-964); nothing is stored. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class LossesToCarryService {

    private static final List<String> NOT_INCLUDED = List.of(
            "A loss of this year is carried only where the return is filed by its last day; an earlier year's, only where that year's was",
            "Losses from a house or a business are not listed here");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final DraftComputationService computationService;
    private final Clock clock;

    /** @throws IllegalArgumentException if the draft is not this account's or is not ready to compute */
    public LossesToCarry lossesToCarry(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        EngineInputs inputs = assembler.assembleAsItStands(email, owned, LocalDate.now(clock)).inputs();
        boolean coarse = !owned.inputs().onboarding().answered().containsAll(EnumSet.allOf(OnboardingStep.class));
        TaxYearId year = inputs.taxYear();
        return new LossesToCarry(owned.draft().getCurrentRevision(), inputs.filing().dueDate(),
                taxCalculator.capitalLossesToCarry(inputs).stream().map(loss -> new LossesToCarry.Loss(loss.arose().label(), loss.shortTerm(),
                        loss.longTerm(), loss.lastUsableIn().label())).toList(),
                coarse, coarse ? Optional.of(computationService.coarseSentence(year)) : Optional.empty(),
                Stream.concat(NOT_INCLUDED.stream(), DraftComputationService.NOT_INCLUDED.stream()).toList());
    }
}
