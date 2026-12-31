package com.thiru.wealthlens.tax.planning.assemble;

import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.Assessee;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.Huf;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.RegimeElectionSnapshot;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.regime.ElectionState;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.portfolio.IntradayTradesAdapter;
import com.thiru.wealthlens.tax.planning.profile.AssesseeKind;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraft;
import com.thiru.wealthlens.tax.planning.workspace.RegimeElectionHistory;
import com.thiru.wealthlens.tax.planning.workspace.RegimeElectionHistoryRepository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The only place {@link EngineInputs} is built ({@code DR 23} A3): a draft, its profile, family, elections and, for the profile
 * that names an account holder, that holder's capital gains (W-502a). Here, and not in the engine, the date is read. What earlier years
 * carried in is what the draft states (W-234).
 */
@Component
@RequiredArgsConstructor
public class EngineInputsAssembler {

    private final DraftService draftService;
    private final TaxProfileService taxProfileService;
    private final FamilyMemberRepository familyMemberRepository;
    private final RegimeElectionHistoryRepository electionHistoryRepository;
    private final CapitalGainsAdapter capitalGainsAdapter;
    private final IntradayTradesAdapter intradayTradesAdapter;
    private final TaxLaw taxLaw;

    /**
     * The inputs for this draft.
     *
     * @param regime the regime to compute under
     * @throws IllegalArgumentException if the draft is not this account's or is not ready to compute
     */
    public Assembled assemble(String email, String draftId, RegimeCode regime, LocalDate asOf) {
        return assemble(email, draftService.ownedDraft(email, draftId), regime, asOf);
    }

    /**
     * The inputs for a draft the caller has already read, so a service that chose the regime from the draft computes from
     * that same read (W-396e).
     *
     * @param owned the caller's {@link DraftService#ownedDraft} of this account's draft; its profile is checked against
     *     {@code email} again here
     * @param regime the regime to compute under
     * @throws IllegalArgumentException if the profile is not this account's or the draft is not ready to compute
     */
    public Assembled assemble(String email, DraftService.OwnedDraft owned, RegimeCode regime, LocalDate asOf) {
        FilingDraft draft = owned.draft();
        TaxYearId year = TaxYearId.of(draft.getTaxYearStart());
        TaxpayerProfile profile = taxProfileService.owned(email, draft.getProfileId());
        Optional<TradeHolder> holder = profile.tradeHolder();
        CapitalGainsInput gains = holder.map(trades -> tradesOf(email, trades, year))
                .orElseGet(() -> CapitalGainsInput.none(asOf.atStartOfDay(ZoneOffset.UTC).toInstant(), "not-the-portfolio-holder"));
        EngineInputs inputs = new EngineInputs(year, regime, TemporalContext.forTaxYear(year, asOf), owned.inputs().entered(),
                assessee(profile), family(profile), owned.inputs().brought(), elections(profile, year), gains,
                owned.inputs().filingFacts());
        return new Assembled(inputs, draft, holder.isPresent());
    }

    /**
     * The inputs under the regime the draft stands on: the one it elected when acted on, else the one that applies with nothing
     * done — an earlier year's choice that continues, or the year's default (D-664 C3a; W-114 C6; W-082e).
     *
     * @throws IllegalArgumentException as {@link #assemble(String, DraftService.OwnedDraft, RegimeCode, LocalDate)}, or if an
     *     earlier choice entered does not fit the year
     */
    public Assembled assembleAsItStands(String email, DraftService.OwnedDraft owned, LocalDate asOf) {
        String election = owned.draft().getRegimeElection();
        if (election != null && !election.isBlank()) {
            return assemble(email, owned, new RegimeCode(election), asOf);
        }
        return asItStands(assemble(email, owned, taxLaw.defaultRegime(TaxYearId.of(owned.draft().getTaxYearStart())), asOf));
    }

    /** Inputs already read, under the regime {@link #assembleAsItStands} would compute them under (W-939). */
    public Assembled asItStands(Assembled assembled) {
        String election = assembled.draft().getRegimeElection();
        return assembled.under(election != null && !election.isBlank() ? new RegimeCode(election)
                : taxLaw.standingRegime(assembled.inputs()));
    }

    /**
     * Inputs for reading a holder's capital gains alone: no entries, no filing, and the facts the rows may read about the person.
     * No figure from them but the head's is meaningful, and nothing they make is stored.
     */
    public EngineInputs forCapitalGains(TaxpayerProfile profile, TaxYearId year, RegimeCode regime, LocalDate asOf,
            CapitalGainsInput gains) {
        return forCapitalGains(onFile(profile), year, regime, asOf, gains);
    }

    /** The same inputs from facts already read, for a caller that asks about many dates or lots of one person (W-685). */
    public EngineInputs forCapitalGains(PersonOnFile person, TaxYearId year, RegimeCode regime, LocalDate asOf, CapitalGainsInput gains) {
        return new EngineInputs(year, regime, TemporalContext.forTaxYear(year, asOf), EnteredFacts.none(), person.assessee(),
                person.family(), LedgerSnapshot.empty(), elections(person.elections(), year), gains, FilingFacts.notYetFurnished(year.endsOn()));
    }

    /** What the rows may read about the person, whatever the year. */
    public PersonOnFile onFile(TaxpayerProfile profile) {
        return new PersonOnFile(assessee(profile), family(profile), electionHistoryRepository.findByProfileId(profile.getId()));
    }

    /** One profile's person, family and every regime election on file. */
    public record PersonOnFile(Assessee assessee, FamilySnapshot family, List<RegimeElectionHistory> elections) {

        public PersonOnFile {
            elections = List.copyOf(elections);
        }
    }

    /**
     * Inputs for one employer's estimate of the year ({@link EmployerView}; W-454b1): the view's entries, nothing brought in,
     * nothing paid, and the facts the rows may read about the person; capital gains only where other-head income was told
     * to the employer (W-454b2), read as {@link #assemble} reads them. Nothing they make is stored.
     *
     * @param owned the caller's {@link DraftService#ownedDraft} of this account's draft; its profile is checked against
     *     {@code email} again here
     * @param view the entries as the employer sees them on {@code asOf}
     * @param told the particulars the view was built with
     */
    public EngineInputs forEmployer(String email, DraftService.OwnedDraft owned, RegimeCode regime, LocalDate asOf,
            EnteredFacts view, Set<FurnishedParticular> told) {
        TaxYearId year = TaxYearId.of(owned.draft().getTaxYearStart());
        TaxpayerProfile profile = taxProfileService.owned(email, owned.draft().getProfileId());
        CapitalGainsInput gains = profile.tradeHolder().filter(trades -> told.contains(FurnishedParticular.OTHER_HEAD_INCOME))
                .map(trades -> tradesOf(email, trades, year))
                .orElseGet(() -> CapitalGainsInput.none(asOf.atStartOfDay(ZoneOffset.UTC).toInstant(), "the-employers-view"));
        return new EngineInputs(year, regime, TemporalContext.forTaxYear(year, asOf), view, assessee(profile), family(profile),
                LedgerSnapshot.empty(), elections(profile, year), gains, FilingFacts.notYetFurnished(year.endsOn()));
    }

    /**
     * The inputs and what they came from.
     *
     * @param capitalGainsIncluded whether the profile's trades' gains were read (W-485)
     */
    public record Assembled(EngineInputs inputs, FilingDraft draft, boolean capitalGainsIncluded) {

        /** The same read of the draft, computed under {@code regime}. */
        public Assembled under(RegimeCode regime) {
            return new Assembled(inputs.under(regime), draft, capitalGainsIncluded);
        }

        /** The same person, trades and day with the draft's own entries {@code changed}, so the trades are read once (W-939). */
        public Assembled with(DraftInputs changed) {
            return new Assembled(new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), changed.entered(), inputs.assessee(),
                    inputs.family(), changed.brought(), inputs.elections(), inputs.capitalGains(), changed.filingFacts()), draft,
                    capitalGainsIncluded);
        }

        /** The same draft read as {@code changed}, the year after it (W-965). */
        public Assembled with(EngineInputs changed) {
            return new Assembled(changed, draft, capitalGainsIncluded);
        }

        /** The same draft, person and year with these entries in place of its own (W-966). */
        public Assembled with(EnteredFacts entered) {
            return new Assembled(new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), entered, inputs.assessee(),
                    inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), inputs.filing()), draft, capitalGainsIncluded);
        }

        /** The same draft, person and day with these capital gains in place of the ones read (W-959). */
        public Assembled with(CapitalGainsInput gains) {
            return new Assembled(new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                    inputs.family(), inputs.ledgers(), inputs.elections(), gains, inputs.filing()), draft, capitalGainsIncluded);
        }
    }

    /** What the holder's trades of the year come to: the capital gains, and the intraday trades taxed as business (W-621). */
    private CapitalGainsInput tradesOf(String email, TradeHolder holder, TaxYearId year) {
        return capitalGainsAdapter.inputFor(email, holder, year)
                .withIntradayTrades(intradayTradesAdapter.tradesFor(email, holder, year));
    }

    private static Assessee assessee(TaxpayerProfile profile) {
        if (profile.getKind() == AssesseeKind.HUF) {
            return new Huf(profile.getResidentialStatus());
        }
        return new Individual(profile.getDateOfBirth(), profile.getResidentialStatus(),
                Optional.ofNullable(profile.getDisability()), Optional.ofNullable(profile.getDateOfDeath()));
    }

    private FamilySnapshot family(TaxpayerProfile profile) {
        List<FamilySnapshot.Member> members = familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(profile.getId()).stream()
                .map(EngineInputsAssembler::member).toList();
        return new FamilySnapshot(members);
    }

    private static FamilySnapshot.Member member(FamilyMember member) {
        return new FamilySnapshot.Member(member.getId(), member.getRelationship(), member.getDateOfBirth(), member.isDependant(),
                Optional.ofNullable(member.getDisability()), Optional.ofNullable(member.getDateOfDeath()),
                member.isMultipleBirthAfterFirstChild(), member.isResidentInIndia());
    }

    private RegimeElectionSnapshot elections(TaxpayerProfile profile, TaxYearId year) {
        return elections(electionHistoryRepository.findByProfileId(profile.getId()), year);
    }

    private static RegimeElectionSnapshot elections(List<RegimeElectionHistory> onFile, TaxYearId year) {
        Map<RegimeCode, ElectionState> states = new HashMap<>();
        for (RegimeElectionHistory history : onFile) {
            if (history.isElectedBy(year)) {
                states.put(new RegimeCode(history.getRegimeCode()), ElectionState.IN_EFFECT);
            }
        }
        return new RegimeElectionSnapshot(states, Map.of());
    }
}
