package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.MissingProof;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.Standing;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.UnsupportedTenancy;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.Outstanding;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EvidenceHeld;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A draft's claim integrity, computed on every request and stored nowhere (W-119c): the draft run as it stands, with
 * every evidenced figure cut to what is held, and with each kind of evidence held to nothing (owner's ruling at build,
 * session 99). A rule whose lines move when a kind is held to nothing is a claim that kind bears on — no list of rules is
 * kept, so a rule added to the pack later is covered with no change here. A rent row says whether the landlord's
 * particulars are on file only where the engine asked for something on its rule (owner's ruling, W-119d): the threshold
 * is the engine's to know.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftClaimIntegrityService {

    /** Stated with every panel beyond what every computation states (W-119c C3a; owner's rulings at build). */
    private static final List<String> NOT_INCLUDED = List.of(
            "Rent is taken as equal each month: a tenancy's rent is cut in proportion to its receipted months (W-119c C3a)",
            "A gap can be the effect of another claim's missing evidence: less rent can move a limit elsewhere");

    /** The kinds of line a claim is (W-119c): the engine's {@code StepKind} names, as {@code ComputedTax} gives them. */
    private static final Set<String> CLAIM_KINDS = Set.of("EXEMPTION", "DEDUCTION");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final ParticularsOnFile particularsOnFile;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, states no due date, or elects a regime the
     *     year does not have
     */
    public DraftClaimIntegrity claimIntegrity(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputsAssembler.Assembled assembled = assembler.assembleAsItStands(email, owned, today);
        EngineInputs inputs = assembled.inputs();
        return new DraftClaimIntegrity(today, inputs.regime().value(), assembled.draft().getCurrentRevision(),
                rows(inputs, owned.inputs().evidence(), particularsOnFile.of(owned.inputs().thirdParties(), owned.entryIds())),
                Stream.concat(DraftComputationService.NOT_INCLUDED.stream(), NOT_INCLUDED.stream()).toList());
    }

    /** The rows, by rule id; separate from {@link #claimIntegrity} so it is tested on the engine alone. */
    List<DraftClaimIntegrity.Row> rows(EngineInputs inputs, EvidenceHeld held, ThirdPartyParticulars particulars) {
        EvidencedFacts facts = new EvidencedFacts(inputs.entered(), held, inputs.taxYear());
        ComputedTax standing = taxCalculator.compute(inputs);
        Map<String, Money> asItStands = byRule(standing);
        Set<String> asked = new TreeSet<>();
        standing.workings().notices().forEach(notice -> asked.addAll(notice.relatedRules()));
        ComputedTax supported = taxCalculator.compute(with(inputs, facts.supported()));
        Map<String, Money> evidenced = byRule(supported);
        Map<String, Set<EvidenceKind>> bearsOn = new TreeMap<>();
        for (EvidenceKind kind : facts.kindsEntered()) {
            Map<String, Money> nothingHeld = byRule(inputs, facts.nothingHeldFor(kind));
            Set<String> rules = new TreeSet<>(asItStands.keySet());
            rules.addAll(nothingHeld.keySet());
            rules.stream().filter(rule -> !amount(asItStands, rule).equals(amount(nothingHeld, rule)))
                    .forEach(rule -> bearsOn.computeIfAbsent(rule, ignored -> new TreeSet<>()).add(kind));
        }
        Sentences sentences = new Sentences(taxLaw.evidenceSentences(inputs.taxYear()));
        List<String> lacking = particulars.landlordsLacking(inputs.entered(), inputs.taxYear().endsOn(), sentences::of);
        List<String> landlordsSay = lacking.isEmpty() ? List.of(sentences.of("LANDLORD_ON_FILE")) : lacking;
        List<UnsupportedTenancy> unsupported = particulars.unsupportedTenancies(inputs.entered(), inputs.taxYear().endsOn());
        List<DraftClaimIntegrity.Row> rows = new ArrayList<>();
        bearsOn.forEach((rule, kinds) -> {
            Money allowed = amount(asItStands, rule);
            Money supportedAmount = amount(evidenced, rule);
            Money gap = allowed.minus(supportedAmount);
            boolean asksLandlord = asked.contains(rule) && kinds.contains(EvidenceKind.RENT_RECEIPTS);
            rows.add(new DraftClaimIntegrity.Row(rule, taxLaw.ruleName(inputs.taxYear(), rule), allowed, supportedAmount, gap, limitedBy(supported, rule),
                    standing(gap), missing(gap, kinds, facts), asksLandlord ? unsupported : List.of(),
                    says(gap, kinds, facts, asksLandlord ? landlordsSay : List.of(), sentences)));
        });
        return List.copyOf(rows);
    }

    private static Standing standing(Money gap) {
        if (gap.equals(Money.ZERO)) {
            return Standing.FULLY_EVIDENCED;
        }
        return gap.isGreaterThan(Money.ZERO) ? Standing.NOT_YET_EVIDENCED : Standing.RISES_WITH_LESS_EVIDENCE;
    }

    /** The kinds that bear on the row and are not held in full, where the row is not yet evidenced (W-847). */
    private static List<MissingProof> missing(Money gap, Set<EvidenceKind> kinds, EvidencedFacts facts) {
        return standing(gap) != Standing.NOT_YET_EVIDENCED ? List.of()
                : kinds.stream().map(kind -> new MissingProof(kind, outstanding(kind, facts)))
                        .filter(proof -> proof.outstanding().months().orElse(0L) > 0
                                || proof.outstanding().amount().orElse(Money.ZERO).isGreaterThan(Money.ZERO)).toList();
    }

    private static Outstanding outstanding(EvidenceKind kind, EvidencedFacts facts) {
        return switch (kind) {
            case RENT_RECEIPTS -> new Outstanding(Optional.empty(), Optional.of(facts.monthsNotReceipted()));
            case JOURNEY_EXPENDITURE -> new Outstanding(Optional.of(facts.travelNotEvidenced()), Optional.empty());
            case QUALIFYING_PAYMENT -> new Outstanding(Optional.of(facts.paymentsNotEvidenced()), Optional.empty());
            default -> new Outstanding(Optional.of(facts.chapterViiiNotEvidenced(kind)), Optional.empty());
        };
    }

    /**
     * @param landlordsSay whether each tenancy's own landlords' particulars are on file (W-464); empty unless the engine asked
     *     for something on the row's rule (r.205(2) asks only above its threshold, which the engine knows and this does not)
     */
    private static List<String> says(Money gap, Set<EvidenceKind> kinds, EvidencedFacts facts,
            List<String> landlordsSay, Sentences sentences) {
        List<String> says = new ArrayList<>();
        says.add(sentences.of(standing(gap).name()).replace("{amount}", gap.inIndianNotation()));
        if (standing(gap) == Standing.NOT_YET_EVIDENCED) {
            kinds.forEach(kind -> {
                Outstanding outstanding = outstanding(kind, facts);
                says.add(sentences.of(kind.name())
                        .replace("{months}", outstanding.months().map(String::valueOf).orElse(""))
                        .replace("{amount}", outstanding.amount().map(Money::inIndianNotation).orElse("")));
            });
        }
        says.addAll(landlordsSay);
        return says;
    }

    /** The year's sentences; one the content does not word is a pack this cannot speak for. */
    private record Sentences(Map<String, String> byCode) {

        String of(String code) {
            String sentence = byCode.get(code);
            if (sentence == null) {
                throw new IllegalStateException("The year's content has no evidence sentence " + code);
            }
            return sentence;
        }
    }

    private Map<String, Money> byRule(EngineInputs inputs, EnteredFacts entered) {
        return byRule(taxCalculator.compute(with(inputs, entered)));
    }

    /**
     * Each claim's lines added up: an exemption or a deduction, by the kind the engine gives the line. A tax, a rounding
     * or an instalment moves with every figure above it and is no claim.
     */
    private static Map<String, Money> byRule(ComputedTax computed) {
        Map<String, Money> byRule = new TreeMap<>();
        for (ComputedTax.Step step : computed.workings().trace()) {
            if (CLAIM_KINDS.contains(step.kind())) {
                step.out().ifPresent(out -> byRule.merge(step.rule(), out, Money::plus));
            }
        }
        return byRule;
    }

    private static Money amount(Map<String, Money> byRule, String rule) {
        return byRule.getOrDefault(rule, Money.ZERO);
    }

    private static Optional<String> limitedBy(ComputedTax computed, String rule) {
        return computed.workings().trace().stream().filter(step -> step.rule().equals(rule))
                .map(ComputedTax.Step::limitedBy).filter(limit -> limit != null && !limit.isBlank()).findFirst();
    }

    private static EngineInputs with(EngineInputs inputs, EnteredFacts entered) {
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), entered, inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing());
    }
}
