package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A draft's calendar, computed on every request and stored nowhere (W-114 C5a, D-665): up to sixteen runs, counted in {@code DraftCalendarBenchmarkTest}. Each cost is the draft computed
 * again with one action taken, both runs as of the later of the return's due date and today: measured as of today, an
 * instalment still to come would cost nothing, since its interest has not accrued yet (the W-114 probe).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftCalendarService {

    /** Stated with every calendar beyond what every computation states (D-665 C1a). */
    private static final List<String> NOT_INCLUDED = List.of(
            "The end of a leave-travel block, which carries an unused journey into the next block (W-114a C4a)",
            "The employer's cut-off for proofs and the window for a revised return: neither has a cost to measure (W-114b C1a)",
            "That opting out of the default regime with business income binds later years is not priced (W-114b C4a)",
            "Entries are separate actions: their costs overlap and do not add up");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxOptimiser taxOptimiser;
    private final TaxLaw taxLaw;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, states no due date, or elects a regime the
     *     year does not have
     */
    public DraftCalendar calendar(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputsAssembler.Assembled assembled = assembler.assembleAsItStands(email, owned, today);
        EngineInputs inputs = assembled.inputs();
        LocalDate measuredAsOf = latest(inputs.filing().dueDate(), today);
        return new DraftCalendar(today, measuredAsOf, inputs.regime().value(), assembled.draft().getCurrentRevision(),
                entries(inputs, measuredAsOf), Stream.concat(DraftComputationService.NOT_INCLUDED.stream(),
                        NOT_INCLUDED.stream()).toList());
    }

    /** The entries, each cost measured as of {@code measuredAsOf}; separate from {@link #calendar} so it is tested on the engine alone. */
    List<DraftCalendar.Entry> entries(EngineInputs inputs, LocalDate measuredAsOf) {
        FilingFacts filing = inputs.filing();
        ComputedTax base = taxCalculator.compute(at(inputs, measuredAsOf, filing));
        Money baseOwed = owed(base);
        List<DraftCalendar.Entry> entries = new ArrayList<>();
        for (ComputedTax.AdvanceTax.Instalment instalment : base.dues().advanceTax().instalments()) {
            entries.add(new DraftCalendar.Entry(instalment.dueOn(), DraftCalendar.Kind.ADVANCE_TAX_INSTALMENT,
                    "ADV-INSTALMENTS", taxLaw.ruleName(inputs.taxYear(), "ADV-INSTALMENTS"), Optional.of(instalment.stillOwed()), Optional.of(instalment.paidByThen()),
                    Optional.empty(), costOfNotPaying(inputs, measuredAsOf, instalment.dueOn(), instalment.stillOwed(), baseOwed),
                    Optional.empty(), Optional.empty()));
        }
        base.dues().advanceTax().reliefPaidBy().ifPresent(paidBy -> entries.add(reliefEntry(inputs, measuredAsOf, base, paidBy)));
        deductionEntries(inputs).forEach(entries::add);
        electionEntries(inputs).forEach(entries::add);
        entries.add(returnEntry(inputs, measuredAsOf, base));
        entries.sort(Comparator.comparing(DraftCalendar.Entry::on));
        return entries;
    }

    /** Each deduction with room whose filling would save tax, on the year's last day (W-114a C3a); none in a regime that allows none. */
    private List<DraftCalendar.Entry> deductionEntries(EngineInputs inputs) {
        return taxOptimiser.priceDeductionRoom(inputs).stream()
                .filter(room -> room.taxSaved().isGreaterThan(Money.ZERO))
                .map(room -> new DraftCalendar.Entry(inputs.temporal().taxYearEnd(), DraftCalendar.Kind.DEDUCTION_PAID_BY,
                        room.rule(), taxLaw.ruleName(inputs.taxYear(), room.rule()), Optional.of(room.room()), Optional.of(room.counted()), Optional.empty(), room.taxSaved(),
                        Optional.empty(), Optional.empty()))
                .toList();
    }

    /**
     * Each regime the person may move to that costs less than the one that applies with nothing done and that the draft has not
     * elected, on its deadline (W-114b C3a, C4a; W-082e); none where the pack sets the deadline no date of its own.
     */
    private List<DraftCalendar.Entry> electionEntries(EngineInputs inputs) {
        return taxCalculator.regimeElection(inputs).stream()
                .filter(due -> due.by().isPresent() && due.bill().isLessThan(due.standingBill())
                        && !due.regime().equals(inputs.regime().value()))
                .map(due -> new DraftCalendar.Entry(due.by().orElseThrow(), DraftCalendar.Kind.REGIME_ELECTION,
                        due.regime() + due.withdraws().map(earlier -> " · withdraws " + earlier).orElse("")
                                + due.form().map(form -> " · Form No. " + form).orElse(""),
                        taxLaw.regimeName(inputs.taxYear(), due.regime()), Optional.empty(),
                        Optional.empty(), Optional.empty(), due.standingBill().minus(due.bill()), Optional.empty(),
                        Optional.of(new DraftCalendar.RegimeChange(due.regime(), due.withdraws(),
                                due.withdraws().map(earlier -> taxLaw.regimeName(inputs.taxYear(), earlier)), due.form()))))
                .toList();
    }

    /** s.425(4): the advance tax still owed at the last instalment, paid by the relief's day. */
    private DraftCalendar.Entry reliefEntry(EngineInputs inputs, LocalDate measuredAsOf, ComputedTax base, LocalDate paidBy) {
        Money stillOwed = base.dues().advanceTax().instalments().stream()
                .max(Comparator.comparing(ComputedTax.AdvanceTax.Instalment::dueOn))
                .map(ComputedTax.AdvanceTax.Instalment::stillOwed).orElse(Money.ZERO);
        return new DraftCalendar.Entry(paidBy, DraftCalendar.Kind.DEFERMENT_RELIEF_PAID_BY, "INT-DEFERMENT",
                taxLaw.ruleName(inputs.taxYear(), "INT-DEFERMENT"),
                Optional.of(stillOwed), Optional.of(inputs.filing().advanceTaxPaidBy(paidBy)), Optional.empty(),
                costOfNotPaying(inputs, measuredAsOf, paidBy, stillOwed, owed(base)), Optional.empty(), Optional.empty());
    }

    /**
     * The return: furnished, what furnishing it when it was cost against furnishing it on the due date; not furnished, what
     * furnishing it a day late would cost, or, once the due date has passed, what has run since.
     */
    private DraftCalendar.Entry returnEntry(EngineInputs inputs, LocalDate measuredAsOf, ComputedTax base) {
        FilingFacts filing = inputs.filing();
        LocalDate due = filing.dueDate();
        Money onTime = owed(taxCalculator.compute(at(inputs, due, furnishedOn(filing, due))));
        Money cost;
        if (filing.furnishedOn().isPresent() || measuredAsOf.isAfter(due)) {
            cost = owed(base).minus(onTime);
        } else {
            LocalDate dayLate = due.plusDays(1);
            cost = owed(taxCalculator.compute(at(inputs, dayLate, furnishedOn(filing, dayLate)))).minus(onTime);
        }
        Optional<Money> payable = Optional.of(base.figures().finalAmount()).filter(amount -> amount.isGreaterThan(Money.ZERO));
        return new DraftCalendar.Entry(due, DraftCalendar.Kind.RETURN_DUE, "INT-LATE-RETURN",
                taxLaw.ruleName(inputs.taxYear(), "INT-LATE-RETURN"), payable, Optional.empty(),
                filing.furnishedOn(), cost.floorAtZero(), dueDateNotice(base), Optional.empty());
    }

    /** What the computation says of a stated due date the law does not give (W-628). */
    private static Optional<String> dueDateNotice(ComputedTax base) {
        return base.workings().notices().stream().filter(notice -> notice.relatedRules().contains("RETURN-DUE-DATE"))
                .map(ComputedTax.Notice::message).findFirst();
    }

    /** The interest and fees {@code amount} paid on {@code paidOn} would have saved; nil, with no run, where nothing is owed. */
    private Money costOfNotPaying(EngineInputs inputs, LocalDate measuredAsOf, LocalDate paidOn, Money amount, Money baseOwed) {
        if (!amount.isGreaterThan(Money.ZERO)) {
            return Money.ZERO;
        }
        FilingFacts filing = inputs.filing();
        List<FilingFacts.Payment> paid = new ArrayList<>(filing.advanceTaxPaid());
        paid.add(new FilingFacts.Payment(paidOn, amount));
        FilingFacts withPayment = new FilingFacts(filing.dueDate(), filing.furnishedOn(), paid, filing.taxAtSource(),
                filing.selfAssessmentPaid(), filing.declarations(), filing.refundGrantedOn(), filing.revisedReturn());
        return baseOwed.minus(owed(taxCalculator.compute(at(inputs, measuredAsOf, withPayment)))).floorAtZero();
    }

    /** {@code filing} with its first return furnished on {@code on}; one revised before that day is then the return itself. */
    private static FilingFacts furnishedOn(FilingFacts filing, LocalDate on) {
        return new FilingFacts(filing.dueDate(), Optional.of(on), filing.advanceTaxPaid(), filing.taxAtSource(),
                filing.selfAssessmentPaid(), filing.declarations(), filing.refundGrantedOn(),
                filing.revisedReturn().filter(revised -> !revised.furnishedOn().isBefore(on)));
    }

    /** {@code inputs} as of {@code asOf} with {@code filing}; nothing else moves, the portfolio included. */
    private static EngineInputs at(EngineInputs inputs, LocalDate asOf, FilingFacts filing) {
        return new EngineInputs(inputs.taxYear(), inputs.regime(), TemporalContext.forTaxYear(inputs.taxYear(), asOf),
                inputs.entered(), inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(),
                inputs.capitalGains(), filing);
    }

    private static Money owed(ComputedTax tax) {
        return tax.dues().interestAndFees().stream().map(ComputedTax.Owed::amount).reduce(Money.ZERO, Money::plus);
    }

    private static LocalDate latest(LocalDate one, LocalDate other) {
        return one.isAfter(other) ? one : other;
    }
}
