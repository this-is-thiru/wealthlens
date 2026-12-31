package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.CertificateLayout;
import com.thiru.wealthlens.tax.engine.api.OmittedIncome;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.documents.ingest.DocumentType;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A draft's completeness, computed on every request and stored nowhere (W-115 C7a, D-670; W-324): the deduction rooms the
 * calendar prices, the rent room, and any omitted other-source income on the year's confirmed AIS (Form No. 168), each
 * measured by the engine on its own run and ranked by the tax change it makes. An item worth nothing is dropped (C6a).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DraftCompletenessService {

    /** F33.3: the top five surfaced (PRD F33.3). */
    private static final int SURFACED = 5;

    /** Stated with every completeness beyond what every computation states (D-670 C1a, C4a, C6a; W-324 C4a). */
    private static final List<String> NOT_INCLUDED = List.of(
            "Income not reported on a confirmed AIS (or under an unmapped AIS code): omitted income is measured only from"
                    + " mapped items of the year's confirmed AIS",
            "Interest on a loan for an owned house, leave travel and education-loan interest: none has a bound at the"
                    + " draft's own facts (W-115 C1a)",
            "Where no home is entered, rent is measured for one home occupied the whole year (W-115 C4a)",
            "Items overlap: entering all of them need not save the sum of their worths");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxLaw taxLaw;
    private final TaxOptimiser taxOptimiser;
    private final DepartmentFiguresService departmentFiguresService;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, or elects a regime the year does not have
     */
    public DraftCompleteness completeness(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputsAssembler.Assembled assembled = assembler.assembleAsItStands(email, owned, today);
        List<DepartmentFigures.Item> aisItems = departmentFiguresService.confirmedAisItemsIfEnabled(email, owned.draft());
        List<DraftCompleteness.Item> ranked = items(assembled.inputs(), aisItems);
        List<DraftCompleteness.Item> top = ranked.subList(0, Math.min(SURFACED, ranked.size()));
        return new DraftCompleteness(today, assembled.inputs().regime().value(), assembled.draft().getCurrentRevision(), top,
                ranked.subList(top.size(), ranked.size()),
                top.stream().map(DraftCompleteness.Item::worth).reduce(Money.ZERO, Money::plus),
                Stream.concat(DraftComputationService.NOT_INCLUDED.stream(), NOT_INCLUDED.stream()).toList());
    }

    /** Every item worth something, largest first, ties by rule; separate from {@link #completeness} so it is tested on the engine alone. */
    List<DraftCompleteness.Item> items(EngineInputs inputs) {
        return items(inputs, List.of());
    }

    /** Every item worth something including omitted AIS income, largest first, ties by rule (W-324). */
    List<DraftCompleteness.Item> items(EngineInputs inputs, List<DepartmentFigures.Item> aisItems) {
        return ranked(Stream.of(deductionRooms(inputs), rentRoom(inputs), omittedIncome(inputs, aisItems)).flatMap(List::stream));
    }

    /** The Chapter VIII rooms worth something, ranked as {@link #items} ranks; onboarding's step 4 (W-122a C3a). */
    List<DraftCompleteness.Item> deductionRooms(EngineInputs inputs) {
        return ranked(taxOptimiser.priceDeductionRoom(inputs).stream().map(room -> new DraftCompleteness.Item(room.rule(),
                nameOf(inputs, room.rule()), DraftCompleteness.Direction.REDUCES, room.counted(), room.room(), Optional.empty(), Optional.empty(),
                room.taxSaved())));
    }

    /** The rent room, where it is worth something; onboarding's step 2 (W-122a C3a). */
    List<DraftCompleteness.Item> rentRoom(EngineInputs inputs) {
        return ranked(taxOptimiser.priceRentRoom(inputs).stream().map(rent -> new DraftCompleteness.Item(rent.rule(),
                nameOf(inputs, rent.rule()), DraftCompleteness.Direction.REDUCES, rent.counted(), rent.room(), Optional.of(rent.rentNeeded()),
                rent.location(), rent.taxSaved())));
    }

    /**
     * Omitted other-source income from the year's confirmed AIS whose mapped kind exceeds what the draft entered, each priced
     * by a second run of the engine (F33.2; W-324 C1a, C2a).
     */
    List<DraftCompleteness.Item> omittedIncome(EngineInputs inputs, List<DepartmentFigures.Item> aisItems) {
        return ranked(reportedNotEntered(inputs, aisItems).stream().map(income -> new DraftCompleteness.Item(income.rule(),
                nameOf(inputs, income.rule()), DraftCompleteness.Direction.RAISES, income.entered(), income.omitted(), Optional.empty(),
                Optional.empty(), taxOptimiser.priceOmittedIncome(inputs, income.kind(), income.omitted()))));
    }

    /** The income of {@link #omittedIncome}, not priced. */
    List<OmittedIncome> reportedNotEntered(EngineInputs inputs, List<DepartmentFigures.Item> aisItems) {
        if (aisItems.isEmpty()) {
            return List.of();
        }
        List<CertificateLayout.IncomeMapping> mappings = taxLaw
                .certificate(inputs.taxYear(), new CertificateCode(DocumentType.FORM_168.name()))
                .map(CertificateLayout::incomeMappings)
                .orElse(List.of());
        if (mappings.isEmpty()) {
            return List.of();
        }
        Map<OtherSourceKind, Money> departmentTotals = new EnumMap<>(OtherSourceKind.class);
        Map<OtherSourceKind, String> rulesByKind = new EnumMap<>(OtherSourceKind.class);
        for (DepartmentFigures.Item item : aisItems) {
            if (item.amount().isEmpty() || !item.amount().get().isGreaterThan(Money.ZERO)) {
                continue;
            }
            mappings.stream().filter(mapping -> mapping.matches(item.informationCode(), item.category())).findFirst()
                    .ifPresent(mapping -> {
                        departmentTotals.merge(mapping.otherSourceKind(), item.amount().get(), Money::plus);
                        rulesByKind.putIfAbsent(mapping.otherSourceKind(), mapping.rule());
                    });
        }
        List<OmittedIncome> reported = new ArrayList<>();
        departmentTotals.forEach((kind, total) -> {
            Money entered = inputs.entered().otherSourceItems().stream().filter(item -> item.kind() == kind)
                    .map(OtherSourceItem::beforeTax).reduce(Money.ZERO, Money::plus);
            if (total.isGreaterThan(entered)) {
                reported.add(new OmittedIncome(kind, rulesByKind.get(kind), entered, total.minus(entered)));
            }
        });
        return List.copyOf(reported);
    }

    private String nameOf(EngineInputs inputs, String rule) {
        return taxLaw.ruleName(inputs.taxYear(), rule);
    }

    private static List<DraftCompleteness.Item> ranked(Stream<DraftCompleteness.Item> items) {
        return items
                .filter(item -> item.worth().isGreaterThan(Money.ZERO))
                .sorted(Comparator.comparing(DraftCompleteness.Item::worth, Comparator.<Money>reverseOrder())
                        .thenComparing(DraftCompleteness.Item::rule))
                .toList();
    }
}
