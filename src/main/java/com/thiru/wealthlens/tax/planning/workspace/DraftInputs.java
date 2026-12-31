package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A draft's document: the year's entries, the engine's own model, and what has been paid (D-441 C1a, D-442 C1a).
 *
 * @param entered the entries
 * @param filing the due date, which may not be known while drafting, and tax already paid
 * @param brought what earlier years carried in, as the user's last return states it (W-234, D-445)
 * @param thirdParties the landlords and lenders this draft relies on ({@code DR 15} F3; W-239a, D-506); none when absent,
 *     which every draft stored before W-239a is, since none could name one
 * @param evidence what the person can show for their claims (W-119b); never handed to the engine, and nothing when
 *     absent, which every draft stored before W-119b is
 * @param onboarding which groups of questions the person has answered (W-122a); never handed to the engine, and none when
 *     absent, which every draft stored before W-122a is
 * @param employerYears each employment's year as its employer saw it, for the salary TDS projection (W-454a); never
 *     handed to the engine, and none when absent, which every draft stored before W-454a is
 */
public record DraftInputs(EnteredFacts entered, Filing filing, LedgerSnapshot brought, ThirdParties thirdParties,
        EvidenceHeld evidence, Onboarding onboarding, List<EmployerYear> employerYears) {

    public DraftInputs {
        thirdParties = thirdParties == null ? ThirdParties.NONE : thirdParties;
        evidence = evidence == null ? EvidenceHeld.NONE : evidence;
        onboarding = onboarding == null ? Onboarding.NONE : onboarding;
        employerYears = employerYears == null ? List.of() : List.copyOf(employerYears);
    }

    /**
     * What was filed and paid, as the engine reads it.
     *
     * @throws IllegalArgumentException where no due date is stated, a patch that removed {@code /filing} whole included
     */
    public FilingFacts filingFacts() {
        if (filing == null) {
            throw ComputationRefusal.noLastDayToFile();
        }
        return filing.toFilingFacts();
    }

    static DraftInputs blank() {
        return new DraftInputs(EnteredFacts.none(), new Filing(null, null, List.of(), null, List.of(), Map.of(), null, null, null), LedgerSnapshot.empty(),
                ThirdParties.NONE, EvidenceHeld.NONE, Onboarding.NONE, List.of());
    }

    /**
     * A stored draft's inputs, read for a job that is not editing it (retention, W-239a). Its family links are not named by id
     * (W-503): these readers take its third parties and onboarding, never a family member; {@code DraftService} reads those.
     */
    public static DraftInputs of(FilingDraft draft) {
        return DraftInputsMapper.read(draft.getInputsJson());
    }

    /**
     * Ids of the profile's landlords and lenders, as the draft names them. Retention keeps a named record to two years past
     * the last tax year naming it ({@code DR 14} O5).
     *
     * @param tenancyLandlords which named landlord lets which tenancy, so an employer's need for a tenancy's landlords'
     *     particulars (Rules 2026 r.205(2) Table Sl. 1) is answered per tenancy (W-456); none in a draft stored before.
     *     The tenancy is named by the id the draft gave it (W-504a)
     * @param loanLenders which named lender lent which loan of which house property (Sl. 3; W-456); none in a draft stored
     *     before. The house property and loan are named by the ids the draft gave them (W-504a)
     */
    public record ThirdParties(List<String> landlordIds, List<String> lenderIds, List<TenancyLandlord> tenancyLandlords,
            List<LoanLender> loanLenders) {

        static final ThirdParties NONE = new ThirdParties(List.of(), List.of(), List.of(), List.of());

        public ThirdParties {
            landlordIds = landlordIds == null ? List.of() : List.copyOf(landlordIds);
            lenderIds = lenderIds == null ? List.of() : List.copyOf(lenderIds);
            tenancyLandlords = tenancyLandlords == null ? List.of() : List.copyOf(tenancyLandlords);
            loanLenders = loanLenders == null ? List.of() : List.copyOf(loanLenders);
        }

        /** The ids linked to the tenancy with id {@code tenancyId} (W-504a). */
        public List<String> landlordsOf(String tenancyId) {
            return tenancyLandlords.stream().filter(link -> link.tenancyId().equals(tenancyId))
                    .map(TenancyLandlord::landlordId).toList();
        }

        /** The ids linked to the loan with id {@code loanId} of the house property with id {@code houseId} (W-504a). */
        public List<String> lendersOf(String houseId, String loanId) {
            return loanLenders.stream().filter(link -> link.houseId().equals(houseId) && link.loanId().equals(loanId))
                    .map(LoanLender::lenderId).toList();
        }

        /**
         * Refuses a link to a party the draft does not name, as an employer year's is. A link to a tenancy, house property
         * or loan the entries do not hold is refused earlier, by id ({@link DraftEntryIds}, W-504a).
         *
         * @throws IllegalArgumentException naming the link
         */
        public void requireFits() {
            for (int i = 0; i < tenancyLandlords.size(); i++) {
                TenancyLandlord link = tenancyLandlords.get(i);
                requireNamed("/thirdParties/tenancyLandlords/" + i + "/landlordId", link.landlordId(), landlordIds,
                        "/thirdParties/landlordIds");
            }
            for (int i = 0; i < loanLenders.size(); i++) {
                LoanLender link = loanLenders.get(i);
                requireNamed("/thirdParties/loanLenders/" + i + "/lenderId", link.lenderId(), lenderIds,
                        "/thirdParties/lenderIds");
            }
        }

        private static void requireNamed(String at, String id, List<String> named, String list) {
            if (!named.contains(id)) {
                throw DraftEntryRefusal.of(DraftEntryRefusal.Reason.NOT_ENTERED, at, at + " " + id + " is not one of " + list);
            }
        }

        /** One landlord of one tenancy, by the tenancy's id; a tenancy let by several has a link for each (W-504a). */
        public record TenancyLandlord(String tenancyId, String landlordId) {
        }

        /** One lender of one loan of one house property, by their ids (W-504a). */
        public record LoanLender(String houseId, String loanId, String lenderId) {
        }
    }

    /**
     * The steps the person has marked answered, "nothing to enter" included (W-122a C1a); any may be marked or opened
     * again at any time (C4a). Set by the person, never inferred from the entries.
     */
    public record Onboarding(Set<OnboardingStep> answered) {

        static final Onboarding NONE = new Onboarding(Set.of());

        public Onboarding {
            answered = answered == null || answered.isEmpty() ? Set.of()
                    : Collections.unmodifiableSet(EnumSet.copyOf(answered));
        }
    }

    /**
     * The engine's {@link FilingFacts} once the due date is stated; {@code dueDate} and {@code furnishedOn} may be null until
     * then. {@code declarations} are the person's answers to the year's questions (W-090a2); none when absent, which every
     * draft stored before W-090a2 is, since none could answer one. {@code refundGrantedOn} is null until a refund is granted,
     * which every draft stored before W-112b is. {@code ofWhichByEmployer} is the part of {@code taxAtSource} the employer
     * deducts for the full year, null where not stated, which every draft stored before W-113 is (D-664 C1a); where every
     * employment's year with its employer is entered, the forecast replaces it with the employer's projection (W-465). The
     * engine reads only the total. {@code revisedReturn} is null where the return was not revised, which every draft stored before
     * W-631 is; {@code furnishedOn} is then the only return's day, and otherwise the first one's.
     */
    public record Filing(LocalDate dueDate, LocalDate furnishedOn, List<FilingFacts.Payment> advanceTaxPaid, Money taxAtSource,
            List<FilingFacts.Payment> selfAssessmentPaid, Map<DeclarationCode, Declaration> declarations,
            LocalDate refundGrantedOn, Money ofWhichByEmployer, FilingFacts.RevisedReturn revisedReturn) {

        public Filing {
            declarations = declarations == null ? Map.of() : Map.copyOf(declarations);
            if (ofWhichByEmployer != null && (ofWhichByEmployer.isLessThan(Money.ZERO)
                    || ofWhichByEmployer.isGreaterThan(taxAtSource == null ? Money.ZERO : taxAtSource))) {
                throw new IllegalArgumentException("/filing/ofWhichByEmployer must be nil or more and no more than"
                        + " /filing/taxAtSource, of which it is a part");
            }
            if (revisedReturn != null) {
                revisedReturn.requireFollows(Optional.ofNullable(furnishedOn));
            }
        }

        /** The employer's part of tax at source, where the person has stated it. */
        public Optional<Money> byEmployer() {
            return Optional.ofNullable(ofWhichByEmployer);
        }

        /** @throws IllegalArgumentException if no due date is stated */
        public FilingFacts toFilingFacts() {
            if (dueDate == null) {
                throw ComputationRefusal.noLastDayToFile();
            }
            return new FilingFacts(dueDate, Optional.ofNullable(furnishedOn), advanceTaxPaid,
                    taxAtSource == null ? Money.ZERO : taxAtSource, selfAssessmentPaid, declarations,
                    Optional.ofNullable(refundGrantedOn), Optional.ofNullable(revisedReturn));
        }
    }
}
