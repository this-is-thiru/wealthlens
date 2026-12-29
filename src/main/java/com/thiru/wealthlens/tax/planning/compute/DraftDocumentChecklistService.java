package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.ClaimPlaybook;
import com.thiru.wealthlens.tax.engine.api.PricedClaim;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.api.TaxOptimiser;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.HouseProperty;
import com.thiru.wealthlens.tax.engine.input.HousingLoan;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.compute.DraftClaimIntegrity.UnsupportedTenancy;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.Document;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.Outstanding;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.State;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.UnsupportedLoan;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.EvidenceHeld;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A draft's documentation checklist, computed on every request and stored nowhere (W-120): the claims the engine prices
 * as made, each catalogue document with the record the catalogue names for it read from the draft's evidence, its
 * profile or the engine's facts. Which record answers a document is catalogue data, so a claim catalogued later is
 * covered with no change here; the landlord's particulars are asked only where the engine raised r.205(2)'s notice.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DraftDocumentChecklistService {

    /** Stated with every checklist beyond what every computation states (W-120 C4a; D-718). */
    static final List<String> NOT_INCLUDED = List.of(
            "Only claims in the claim catalogue list their documents; a deduction or exemption not yet catalogued lists none",
            "Payments under every qualifying payment code are evidenced together: own pension and investment share one figure",
            "Rent receipts are counted over every tenancy together",
            "Conditions that are not documents, such as how a payment was made, are applied in the computation itself");

    private final DraftService draftService;
    private final EngineInputsAssembler assembler;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final TaxOptimiser taxOptimiser;
    private final ParticularsOnFile particularsOnFile;
    private final Clock clock;

    /**
     * @throws IllegalArgumentException if the draft is not this account's, states no due date, or elects a regime the
     *     year does not have
     */
    public DraftDocumentChecklist checklist(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        LocalDate today = LocalDate.now(clock);
        EngineInputsAssembler.Assembled assembled = assembler.assembleAsItStands(email, owned, today);
        EngineInputs inputs = assembled.inputs();
        return new DraftDocumentChecklist(today, inputs.regime().value(), assembled.draft().getCurrentRevision(),
                claims(inputs, owned.inputs().evidence(), particularsOnFile.of(owned.inputs().thirdParties(), owned.entryIds())),
                Stream.concat(DraftComputationService.NOT_INCLUDED.stream(), NOT_INCLUDED.stream()).toList());
    }

    /** The claims and their documents; separate from {@link #checklist} so it is tested on the engine alone. */
    List<DraftDocumentChecklist.Claim> claims(EngineInputs inputs, EvidenceHeld held, ThirdPartyParticulars particulars) {
        Reading reading = reading(inputs, held, particulars);
        return taxOptimiser.priceClaims(inputs).stream().map(PricedClaim::playbook)
                .map(playbook -> new DraftDocumentChecklist.Claim(playbook.rule(), playbook.plainName(),
                        playbook.guidance().evidence().stream().map(item -> document(playbook, item, reading)).toList()))
                .toList();
    }

    /** What the draft, its profile and the engine show, for reading each record the catalogue names. */
    Reading reading(EngineInputs inputs, EvidenceHeld held, ThirdPartyParticulars particulars) {
        Set<String> asked = new TreeSet<>();
        taxCalculator.compute(inputs).workings().notices().forEach(notice -> asked.addAll(notice.relatedRules()));
        Map<String, String> sentences = taxLaw.evidenceSentences(inputs.taxYear());
        UnaryOperator<String> sentence = code -> Reading.sentenceOf(sentences, code);
        return new Reading(new EvidencedFacts(inputs.entered(), held, inputs.taxYear()),
                new Lacking<>(particulars.unsupportedTenancies(inputs.entered(), inputs.taxYear().endsOn()),
                        particulars.landlordsLacking(inputs.entered(), inputs.taxYear().endsOn(), sentence)),
                new Lacking<>(particulars.unsupportedLoans(inputs.entered()), particulars.lendersLacking(inputs.entered(), sentence)), asked, certificatesHeld(inputs), sentences);
    }

    private static Document document(ClaimPlaybook playbook, ClaimPlaybook.Evidence item, Reading reading) {
        Optional<String> askFor = playbook.guidance().askWhom().stream()
                .filter(request -> request.whom().equals(item.from())).map(ClaimPlaybook.Request::askFor).findFirst();
        Reading.Read read = reading.of(item.recordedAs(), playbook.rule());
        return new Document(item.name(), item.closedBy(), item.from(), askFor, read.state(), read.outstanding(),
                read.says(), read.unsupportedTenancies(), read.unsupportedLoans());
    }

    private static boolean certificatesHeld(EngineInputs inputs) {
        return inputs.entered().houseProperties().stream().map(HouseProperty::loans).flatMap(List::stream)
                .allMatch(HousingLoan::lenderCertificateHeld);
    }

    /**
     * What lacks another party's particulars.
     *
     * @param entries the tenancies or the loans, none when all have them
     * @param sentences one for each of them
     */
    record Lacking<T>(List<T> entries, List<String> sentences) {
    }

    /**
     * What the draft shows for each record the catalogue names, by its name: the catalogue's type is inside the engine,
     * so a name this does not read is refused rather than shown as held ({@code DraftDocumentChecklistServiceTest}
     * holds every name the catalogue can give to a case here).
     *
     * @param landlordsLacking the tenancies lacking their own landlords' particulars
     * @param lendersLacking the loans lacking their own lenders' particulars
     */
    record Reading(EvidencedFacts facts, Lacking<UnsupportedTenancy> landlordsLacking, Lacking<UnsupportedLoan> lendersLacking,
            Set<String> asked, boolean certificatesHeld, Map<String, String> sentences) {

        record Read(State state, Optional<Outstanding> outstanding, String says, List<UnsupportedTenancy> unsupportedTenancies,
                List<UnsupportedLoan> unsupportedLoans) {

            Read(State state, Optional<Outstanding> outstanding, String says) {
                this(state, outstanding, says, List.of(), List.of());
            }
        }

        Read of(String record, String rule) {
            return switch (record) {
                case "RENT_RECEIPTS" -> months(facts.monthsNotReceipted());
                case "JOURNEY_EXPENDITURE" -> amount(facts.travelNotEvidenced(), record);
                case "QUALIFYING_PAYMENT" -> amount(facts.paymentsNotEvidenced(), record);
                case "HEALTH_PAYMENT", "DONATION", "DEPENDANT_SUPPORT" ->
                        amount(facts.chapterViiiNotEvidenced(EvidenceKind.valueOf(record)), record);
                case "LANDLORD_PARTICULARS" -> asked.contains(rule)
                        ? particulars(landlordsLacking.sentences(), "LANDLORD_ON_FILE", landlordsLacking.entries(), List.of())
                        : new Read(State.NOT_ASKED, Optional.empty(), sentence("LANDLORD_NOT_ASKED"));
                case "LENDER_PARTICULARS" ->
                        particulars(lendersLacking.sentences(), "LENDER_ON_FILE", List.of(), lendersLacking.entries());
                case "LENDER_CERTIFICATE" ->
                        onFile(certificatesHeld, "LENDER_CERTIFICATE_HELD", "LENDER_CERTIFICATE_NOT_HELD");
                case "NOT_RECORDED" -> new Read(State.NOT_RECORDED, Optional.empty(), sentence("NOT_RECORDED"));
                default -> throw new IllegalStateException("The claim catalogue names a record this checklist cannot"
                        + " read: " + record);
            };
        }

        private Read months(long notReceipted) {
            if (notReceipted == 0) {
                return new Read(State.HELD, Optional.empty(), sentence("FULLY_EVIDENCED"));
            }
            return new Read(State.NOT_HELD, Optional.of(new Outstanding(Optional.empty(), Optional.of(notReceipted))),
                    sentence("RENT_RECEIPTS").replace("{months}", Long.toString(notReceipted)));
        }

        private Read amount(Money notEvidenced, String record) {
            if (!notEvidenced.isGreaterThan(Money.ZERO)) {
                return new Read(State.HELD, Optional.empty(), sentence("FULLY_EVIDENCED"));
            }
            return new Read(State.NOT_HELD, Optional.of(new Outstanding(Optional.of(notEvidenced), Optional.empty())),
                    sentence(record).replace("{amount}", notEvidenced.inIndianNotation()));
        }

        private Read particulars(List<String> lacking, String heldSentence, List<UnsupportedTenancy> tenancies,
                List<UnsupportedLoan> loans) {
            return lacking.isEmpty() ? new Read(State.HELD, Optional.empty(), sentence(heldSentence))
                    : new Read(State.NOT_HELD, Optional.empty(), String.join(" ", lacking), tenancies, loans);
        }

        private Read onFile(boolean held, String heldSentence, String notHeldSentence) {
            return held ? new Read(State.HELD, Optional.empty(), sentence(heldSentence))
                    : new Read(State.NOT_HELD, Optional.empty(), sentence(notHeldSentence));
        }

        private String sentence(String code) {
            return sentenceOf(sentences, code);
        }

        static String sentenceOf(Map<String, String> sentences, String code) {
            String sentence = sentences.get(code);
            if (sentence == null) {
                throw new IllegalStateException("The year's content has no evidence sentence " + code);
            }
            return sentence;
        }
    }
}
