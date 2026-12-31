package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.election.RegimeOffers;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EmployerFund;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.pipeline.AskedDeclarations;
import com.thiru.wealthlens.tax.engine.rules.cap.Fixed;
import com.thiru.wealthlens.tax.engine.rules.cap.LeastOf;
import com.thiru.wealthlens.tax.engine.rules.cap.PercentOfBase;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentKind;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.DeferredTaxPeriod;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaim;
import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaims;
import com.thiru.wealthlens.tax.engine.rules.definition.FurnishedParticular;
import com.thiru.wealthlens.tax.engine.rules.definition.GiverTaxedGifts;
import com.thiru.wealthlens.tax.engine.rules.definition.LossCarryForward;
import com.thiru.wealthlens.tax.engine.rules.definition.LoweringParticulars;
import com.thiru.wealthlens.tax.engine.rules.definition.ReturnDueDates;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.EmployerFundCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.Explanation;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.registry.GoverningInstruments;
import com.thiru.wealthlens.tax.engine.rules.rounding.RuleRounding;
import com.thiru.wealthlens.tax.engine.rules.temporal.Provision;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The year's law as the shipped packs state it, and the words the year says it in: what a draft may elect, ask, cite or show
 * without running the engine. It alone refuses a year no pack ships for (W-263), so a run and a price refuse it the same way
 * (W-389d).
 */
@Component
@RequiredArgsConstructor
public class TaxLaw {

    /** The rules a salary certificate's standard deduction and cess are checked against (W-128c). */
    private static final RuleSetId STANDARD_DEDUCTION = new RuleSetId("RS-SAL-STANDARD-DEDUCTION");

    private static final RuleSetId HEALTH_EDUCATION_CESS = new RuleSetId("RS-RATE-HEALTH-EDUCATION-CESS");
    private static final RuleSetId ROUNDING_PAYABLE = new RuleSetId("RS-RATE-ROUND-PAYABLE");

    /** The particulars that may lower a salary deduction (W-454b2). */
    private static final RuleSetId SALARY_DEDUCTION_LOWERING = new RuleSetId("RS-TDS-SALARY-LOWERING");
    private static final RuleSetId SALARY_DEDUCTION_EVIDENCE = new RuleSetId("RS-TDS-SALARY-EVIDENCE");
    private static final RuleSetId START_UP_DEFERRAL = new RuleSetId("RS-TDS-START-UP-DEFERRAL");
    private static final RuleSetId GIVER_TAXED_GIFTS = new RuleSetId("RS-GIFT-GIVER-TAXED");

    /**
     * The rule sets read here, outside any computation: invariant I3 counts their rows as read (D-1231), since an employer's
     * deduction rows (W-454b2, W-454d) are law no node computes with.
     */
    public static final Set<RuleSetId> RULE_SETS_READ_OUTSIDE_A_RUN = Set.of(STANDARD_DEDUCTION, HEALTH_EDUCATION_CESS,
            SALARY_DEDUCTION_LOWERING, SALARY_DEDUCTION_EVIDENCE, START_UP_DEFERRAL, GIVER_TAXED_GIFTS);

    private final RulePackProvider rulePacks;

    /**
     * The year's printed layout of {@code code}, read from the Gazette (W-126a): its parts by heading and its lines by label,
     * for a parser to find them by. Empty where the year's law prescribes no such certificate.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Optional<CertificateLayout> certificate(TaxYearId year, CertificateCode code) {
        return Optional.ofNullable(pack(year).certificates().get(code)).map(CertificateLayout::of);
    }

    /**
     * How each claim of the year is made, by rule id as the pack holds them (W-118): every claim, made or not.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public List<ClaimPlaybook> claimPlaybooks(TaxYearId year) {
        RulePack pack = pack(year);
        return pack.claims().stream().map(claim -> ClaimPlaybook.of(claim, pack)).toList();
    }

    /**
     * What a page calls a rule of the year where its id would be shown (W-765), or each of several joined by {@code " + "}, as a
     * {@link DeductionRoom} that fills two rows joins them (W-813).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     * @throws IllegalStateException where the year's content names no such rule
     */
    public String ruleName(TaxYearId year, String rule) {
        Map<RuleId, Explanation> byRule = pack(year).explanations().byRule();
        return Arrays.stream(rule.split(" \\+ ")).map(id -> nameOf(byRule, year, id)).collect(Collectors.joining(" and "));
    }

    private static String nameOf(Map<RuleId, Explanation> byRule, TaxYearId year, String rule) {
        Explanation explained = byRule.get(new RuleId(rule));
        if (explained == null) {
            throw new IllegalStateException("The content of TY " + year.label() + " has no name for " + rule);
        }
        return explained.name();
    }

    /**
     * A regime of the year in plain words (W-765).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public String regimeName(TaxYearId year, String regime) {
        return pack(year).explanations().regimeTerms().get(new RegimeCode(regime));
    }

    /**
     * What a claim's evidence says in the year's words, by sentence code, each to be filled with {@code {amount}} or
     * {@code {months}} (W-119c C4a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, String> evidenceSentences(TaxYearId year) {
        return pack(year).explanations().sentences().evidence();
    }

    /**
     * What is said of a claim made, in the year's words, by sentence code (W-121 C3a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, String> claimSentences(TaxYearId year) {
        return pack(year).explanations().sentences().claims();
    }

    /**
     * The components a pay line may carry in the year: those under the head Salaries, live in it, by name (W-133a). The head is
     * the declared partition a pay line must sit in (D-090), so a component offered here is one an employment accepts.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public List<PayLineComponent> payLineComponents(TaxYearId year) {
        return pack(year).components().values().stream()
                .filter(component -> component.head().filter(HeadCode.SALARIES::equals).isPresent() && component.lifecycle().isLiveIn(year))
                .map(component -> new PayLineComponent(component.code().value(), component.displayName()))
                .sorted(Comparator.comparing(PayLineComponent::displayName)).toList();
    }

    /**
     * What the pay change may be asked to move in the year, each list by name (W-814).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public PayChoices payChoices(TaxYearId year) {
        RulePack pack = pack(year);
        return new PayChoices(componentsOf(pack, year, ComponentKind.SALARY),
                Arrays.stream(EmployerFund.values()).filter(AllocationSpace::canMove)
                        .map(fund -> pack.funds().get(new EmployerFundCode(fund.name()))).filter(Objects::nonNull)
                        .map(fund -> new PayChoices.Choice(fund.code().value(), fund.displayName()))
                        .sorted(Comparator.comparing(PayChoices.Choice::displayName)).toList(),
                componentsOf(pack, year, ComponentKind.EMPLOYEE_CONTRIBUTION));
    }

    /**
     * What a page calls each part of pay, own contribution and employer's fund of the year, by its code (W-818).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, String> payNames(TaxYearId year) {
        RulePack pack = pack(year);
        return Stream.concat(pack.components().values().stream().map(part -> new PayChoices.Choice(part.code().value(), part.displayName())),
                        pack.funds().values().stream().map(fund -> new PayChoices.Choice(fund.code().value(), fund.displayName())))
                .collect(Collectors.toUnmodifiableMap(PayChoices.Choice::code, PayChoices.Choice::displayName));
    }

    private static List<PayChoices.Choice> componentsOf(RulePack pack, TaxYearId year, ComponentKind kind) {
        return pack.components().values().stream().filter(component -> component.kind() == kind && component.lifecycle().isLiveIn(year))
                .map(component -> new PayChoices.Choice(component.code().value(), component.displayName()))
                .sorted(Comparator.comparing(PayChoices.Choice::displayName)).toList();
    }

    /**
     * The regimes the year's pack offers, sorted by code: what a draft may record as its election (W-395a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public List<RegimeCode> regimes(TaxYearId year) {
        return pack(year).regimes().keySet().stream().sorted(Comparator.comparing(RegimeCode::value)).toList();
    }

    /** The years a whole return is worked out for, earliest first, each with its regimes and kinds of return (W-706). */
    public List<TaxYearChoices> taxYears() {
        return rulePacks.availableYears().stream().sorted(Comparator.comparing(TaxYearId::startYear)).map(year -> {
            RulePack pack = rulePacks.load(year);
            List<TaxYearChoices.OfferedRegime> regimes = pack.regimes().values().stream()
                    .map(regime -> new TaxYearChoices.OfferedRegime(regime.code().value(), regime.displayName(), regime.isDefault()))
                    .sorted(Comparator.comparing(TaxYearChoices.OfferedRegime::code)).toList();
            return new TaxYearChoices(year.startYear(), year.label(), regimes, List.copyOf(returnKinds(pack)),
                    FilingDates.of(returnDueDates(pack, year), year));
        }).toList();
    }

    /** The kinds of return any form of the pack serves, by code. */
    static SortedSet<String> returnKinds(RulePack pack) {
        return pack.itrForms().values().stream().flatMap(form -> form.returnKinds().stream()).map(ReturnKind::value)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * The regime the year's pack calls its default.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public RegimeCode defaultRegime(TaxYearId year) {
        return packForGains(year).regimes().values().stream().filter(RegimeSpec::isDefault).map(RegimeSpec::code)
                .findFirst().orElseThrow(() -> new IllegalStateException("The pack for " + year.label() + " has no default"));
    }

    /**
     * The regime that applies where the person does nothing this year: an earlier choice that continues, else the default
     * (2025 s.202(1), (4)(a)(ii); W-082e).
     *
     * @throws IllegalArgumentException where no pack ships for the year, or an earlier choice entered does not fit it
     */
    public RegimeCode standingRegime(EngineInputs inputs) {
        return RegimeOffers.standing(pack(inputs.taxYear()), inputs);
    }

    /**
     * Why the inputs' regime can no longer be chosen, the return being later than the day the year's pack sets for it; empty where
     * it can (W-626). A computation itself does not refuse, since a return already filed on the choice is still read.
     *
     * @throws IllegalArgumentException where no pack ships for the year, or it has no such regime
     */
    public Optional<String> choiceMissed(EngineInputs inputs) {
        RulePack pack = pack(inputs.taxYear());
        return RegimeOffers.barredByDeadline(regime(pack, inputs.regime()), pack, inputs);
    }

    /**
     * The year's law a salary certificate is checked against (W-128c): the default regime, each regime's standard deduction
     * ceiling — the fixed limb of the rule that applies in it — the cess rate, and the step the amount payable is rounded to
     * (W-486).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     * @throws IllegalStateException where the pack states either in a shape this reading does not know
     */
    public SalaryCertificateLaw salaryCertificateLaw(TaxYearId year) {
        RulePack pack = pack(year);
        Map<RegimeCode, Money> ceilings = new LinkedHashMap<>();
        for (RegimeCode regime : pack.regimes().keySet()) {
            governingVersions(pack, STANDARD_DEDUCTION, year).filter(version -> version.regimes().appliesIn(regime)).findFirst()
                    .ifPresent(version -> ceilings.put(regime, statutoryAmount(version, regime, year)));
        }
        Rate cess = governingVersions(pack, HEALTH_EDUCATION_CESS, year).flatMap(version -> version.cap().stream())
                .filter(PercentOfBase.class::isInstance).map(cap -> ((PercentOfBase) cap).percent()).findFirst()
                .orElseThrow(() -> new IllegalStateException("The pack for " + year.label() + " states no cess rate"));
        Money step = governingVersions(pack, ROUNDING_PAYABLE, year).flatMap(version -> version.rounding().stream())
                .map(RuleRounding::toNearest).findFirst()
                .orElseThrow(() -> new IllegalStateException("The pack for " + year.label() + " states no rounding of the amount payable"));
        return new SalaryCertificateLaw(defaultRegime(year), ceilings, cess, step);
    }

    /**
     * The particulars a person furnishes to an employer that may lower the tax it deducts from salary in the year; any other
     * may only raise it (2025 s.392(4)(b); 1961 s.192(2B) proviso; W-454b2).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     * @throws IllegalStateException where the year's pack states no such list
     */
    public Set<FurnishedParticular> particularsLoweringSalaryDeduction(TaxYearId year) {
        return governingVersions(pack(year), SALARY_DEDUCTION_LOWERING, year).flatMap(version -> version.definition().stream())
                .filter(LoweringParticulars.class::isInstance).map(definition -> ((LoweringParticulars) definition).kinds())
                .findFirst().orElseThrow(() -> new IllegalStateException(
                        "The pack for " + year.label() + " states no particulars that may lower a salary deduction"));
    }

    /**
     * The claims an employer may require evidence for before counting them in the deduction from salary (2025
     * s.392(5)(b), Rules 2026 r.205(2); 1961 r.26C(2); W-454d).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Set<EvidencedClaim> claimsEvidencedForSalaryDeduction(TaxYearId year) {
        return governingVersions(pack(year), SALARY_DEDUCTION_EVIDENCE, year).flatMap(version -> version.definition().stream())
                .filter(EvidencedClaims.class::isInstance).map(definition -> ((EvidencedClaims) definition).claims())
                .findFirst().orElseThrow(() -> new IllegalStateException(
                        "The pack for " + year.label() + " states no claims an employer may require evidence for"));
    }

    /**
     * How long an eligible start-up's share tax is deferred in the year, and the days to pay it after (2025 s.289(3); 1961
     * s.156(2), s.192(1C); W-462).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public DeferredTaxPeriod startUpDeferralPeriod(TaxYearId year) {
        return governingVersions(pack(year), START_UP_DEFERRAL, year).flatMap(version -> version.definition().stream())
                .filter(DeferredTaxPeriod.class::isInstance).map(DeferredTaxPeriod.class::cast)
                .findFirst().orElseThrow(() -> new IllegalStateException(
                        "The pack for " + year.label() + " states no deferral for an eligible start-up's share tax"));
    }

    /**
     * Whether the income of what was given to a {@code relationship} on {@code givenOn} is the giver's in {@code year} (W-968). A year after
     * the last shipped reads the last shipped year's row; a year held for capital gains only states none, so there it is the receiver's.
     *
     * @param relationship what the receiver was to the giver on the day of the gift, by {@code portfolio}'s own name
     */
    public boolean isGiversIncome(TaxYearId year, String relationship, LocalDate givenOn) {
        if (rulePacks.gainsOnlyYears().contains(year)) {
            return false;
        }
        TaxYearId last = rulePacks.availableYears().stream().max(Comparator.comparingInt(TaxYearId::startYear)).orElseThrow();
        TaxYearId read = year.startYear() > last.startYear() ? last : year;
        return governingVersions(pack(read), GIVER_TAXED_GIFTS, read).flatMap(version -> version.definition().stream())
                .filter(GiverTaxedGifts.class::isInstance).map(GiverTaxedGifts.class::cast)
                .anyMatch(gifts -> gifts.isGiversIncome(relationship, givenOn));
    }

    /** The days a year's return is due and the kinds of return they decide between (W-628, W-629). */
    static ReturnDueDates returnDueDates(RulePack pack, TaxYearId year) {
        return governingVersions(pack, RuleSetIds.RS_RETURN_DUE_DATE, year).flatMap(version -> version.definition().stream())
                .filter(ReturnDueDates.class::isInstance).map(ReturnDueDates.class::cast)
                .findFirst().orElseThrow(() -> new IllegalStateException(
                        "The pack for " + year.label() + " does not state when a return is due"));
    }

    /** Each member row's version as a run takes it (W-489b): a version starting inside the year governs where the row says so. */
    private static Stream<RuleVersion> governingVersions(RulePack pack, RuleSetId set, TaxYearId year) {
        TemporalContext t = TemporalContext.forTaxYear(year, year.endsOn());
        return pack.membersOf(List.of(set)).stream().map(pack::rule)
                .map(row -> TemporallyApportionedCap.governingVersion(row, t));
    }

    /** The fixed limb of a standard deduction that is the least of it and the salary; any other shape is refused, never dropped. */
    private static Money statutoryAmount(RuleVersion version, RegimeCode regime, TaxYearId year) {
        return version.cap().filter(LeastOf.class::isInstance).stream().flatMap(cap -> ((LeastOf) cap).limbs().stream())
                .map(LeastOf.Limb::shape).filter(Fixed.class::isInstance).map(shape -> ((Fixed) shape).amount()).findFirst()
                .orElseThrow(() -> new IllegalStateException("The pack for " + year.label() + " states the standard deduction of "
                        + regime.value() + " in a shape other than the least of a fixed amount and the salary; a salary"
                        + " certificate cannot be checked against it"));
    }

    /**
     * The most tax years after the one a loss arose in that the year's pack lets it be carried forward, across every
     * {@link LossCarryForward} row and version — the period a filed computation may have to explain (D-447 C6a, W-137). Empty
     * where the application ships no pack for the year, or the pack carries no loss forward, so a caller can refuse rather
     * than guess.
     */
    public OptionalInt longestCarryForward(TaxYearId year) {
        if (!rulePacks.availableYears().contains(year)) {
            return OptionalInt.empty();
        }
        return rulePacks.load(year).rules().values().stream()
                .flatMap(row -> row.versions().stream())
                .flatMap(version -> version.definition().stream())
                .filter(LossCarryForward.class::isInstance)
                .map(LossCarryForward.class::cast)
                .mapToInt(carry -> carry.span().succeedingYears())
                .max();
    }

    /**
     * The year's law and exec layer versions, in the form {@link ComputedTax#lawAndExec()} pins them: a stored computation whose pins
     * differ was made under law that has since moved (W-138, {@code 13-edge-cases.md} R-8). Empty where no pack ships for the year.
     */
    public Optional<List<String>> packVersions(TaxYearId year) {
        if (!rulePacks.availableYears().contains(year)) {
            return Optional.empty();
        }
        return Optional.of(rulePacks.load(year).layers().values().stream().filter(ref -> ref.layer().affectsComputation())
                .map(Object::toString).sorted().toList());
    }

    /**
     * What a computation says of itself, by code (W-122b, D-720).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, String> computationSentences(TaxYearId year) {
        return pack(year).explanations().sentences().computation();
    }

    /**
     * The computation report's sentences in the year's words, by code (W-123a C3a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, String> reportSentences(TaxYearId year) {
        return pack(year).explanations().sentences().report();
    }

    /**
     * How the year's governing instruments are cited (W-123a C3a).
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public InstrumentCitations instrumentCitations(TaxYearId year) {
        GoverningInstruments instruments = pack(year).instruments();
        return new InstrumentCitations(instruments.act().citation(), instruments.financeAct().citation(),
                instruments.rules().citation());
    }

    /**
     * The verification levels each of {@code ruleIds} the year's pack holds states, across its versions' sources and
     * the instruments that introduced them, by name (W-123a C1a) — a rule it no longer holds is left out, as
     * {@link #ruleChecksums} leaves it.
     *
     * @throws IllegalArgumentException where no pack ships for the year
     */
    public Map<String, Set<String>> verificationLevels(TaxYearId year, Set<String> ruleIds) {
        Map<String, Set<String>> levels = new TreeMap<>();
        pack(year).rules().forEach((id, row) -> {
            if (ruleIds.contains(id.value())) {
                levels.put(id.value(), row.versions().stream()
                        .flatMap(version -> Stream.of(version.provenance().verificationLevel(),
                                version.introducedBy().verificationLevel()))
                        .map(Enum::name)
                        .collect(Collectors.toCollection(TreeSet::new)));
            }
        });
        return levels;
    }

    /**
     * The current checksum of each of {@code ruleIds} the year's pack holds — a rule it no longer holds is left out, so a caller
     * comparing against what it pinned sees that rule as changed (W-138).
     */
    public Map<String, String> ruleChecksums(TaxYearId year, Set<String> ruleIds) {
        Map<String, String> current = new TreeMap<>();
        rulePacks.ruleChecksums(year).forEach((rule, checksum) -> {
            if (ruleIds.contains(rule.value())) {
                current.put(rule.value(), checksum);
            }
        });
        return current;
    }

    /**
     * The questions the year's return asks the person and the engine cannot compute, in code order (W-090a2). Empty where
     * the application ships no pack for the year, so a draft for such a year has nothing to answer.
     */
    public List<DeclarationQuestion> declarations(TaxYearId year) {
        if (!rulePacks.availableYears().contains(year)) {
            return List.of();
        }
        return rulePacks.load(year).declarations().values().stream()
                .sorted(Comparator.comparing(definition -> definition.code().value()))
                .map(definition -> new DeclarationQuestion(definition.code().value(), definition.question(),
                        definition.answerKind().name(), definition.provenance().sourceDescription()))
                .toList();
    }

    /**
     * Refuses answers the year's catalogue does not ask, or answers in the wrong kind — the check a run makes, made when
     * a draft is saved, so a wrong answer is never stored (D-520 C1a).
     *
     * @throws IllegalArgumentException naming the question, where an answer is not one the year asks
     */
    public void requireAsked(TaxYearId year, Map<DeclarationCode, Declaration> answers) {
        if (answers.isEmpty()) {
            return;
        }
        if (!rulePacks.availableYears().contains(year)) {
            throw new IllegalArgumentException("No questions are asked for " + year.label()
                    + ", since no rule pack ships for it; its declarations must be empty");
        }
        AskedDeclarations.of(answers, rulePacks.load(year));
    }

    /**
     * Every section of an Income-tax Act cited by any version of any rule in the packs the application ships, with the citing
     * rule — so a reader outside the engine can name the rules an instrument amending a section may touch (W-236).
     */
    public List<ProvisionCitation> provisionsCited() {
        Set<ProvisionCitation> cited = new LinkedHashSet<>();
        for (TaxYearId year : rulePacks.availableYears()) {
            rulePacks.load(year).rules().forEach((id, row) -> row.versions().forEach(version -> {
                for (Provision provision : List.of(version.provision1961(), version.provision2025())) {
                    CitedSections.actOf(provision).ifPresent(act -> CitedSections.of(provision.reference())
                            .forEach(section -> cited.add(new ProvisionCitation(act, section, id.value()))));
                }
            }));
        }
        return List.copyOf(cited);
    }

    /**
     * Refuses a year held for capital gains only, which no draft can be computed for (W-636, W-749). A year no pack ships for yet
     * passes: its rules may still come.
     *
     * @throws IllegalArgumentException naming the years a draft is worked out for
     */
    public void requireNotGainsOnly(TaxYearId year) {
        if (rulePacks.gainsOnlyYears().contains(year)) {
            throw new IllegalArgumentException("Only capital gains are worked out for " + year.label() + "; a whole year's tax, a draft"
                    + " or a form is worked out for " + shippedLabels());
        }
    }

    /**
     * The year's pack. A year none ships for is the caller's to correct, not a pack defect, so it is refused as their
     * mistake and names the years they may ask for (W-263).
     */
    RulePack pack(TaxYearId year) {
        requireNotGainsOnly(year);
        if (!rulePacks.availableYears().contains(year)) {
            throw new IllegalArgumentException("Tax rules for " + year.label() + " are not available yet; the years available are " + shippedLabels());
        }
        return rulePacks.load(year);
    }

    /**
     * The pack a year's gains and terms are read from: a whole year's, or that of a year held for capital gains only (W-636).
     *
     * @throws IllegalArgumentException where neither ships for the year
     */
    RulePack packForGains(TaxYearId year) {
        return rulePacks.gainsOnlyYears().contains(year) ? rulePacks.loadForGains(year) : pack(year);
    }

    private Set<String> shippedLabels() {
        return new TreeSet<>(rulePacks.availableYears().stream().map(TaxYearId::label).toList());
    }

    static RegimeSpec regime(RulePack pack, RegimeCode code) {
        RegimeSpec spec = pack.regimes().get(code);
        if (spec == null) {
            throw new IllegalArgumentException("The tax year has no regime " + code.value());
        }
        return spec;
    }
}
