package com.thiru.wealthlens.tax.engine.rules.timeline;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rule packs the application serves: each shipped year compiled from the timeline, verified against its lock and
 * validated ({@code PackValidator}, W-393c) once, before anything asks for it (D-210; {@code DR 07} X2).
 *
 * <p>Compiling up front is the point. A timeline that no longer matches a lock then fails where it is made — at
 * startup, naming each rule that moved — instead of on the first request for that year, and no request ever pays
 * for a compile. A pack whose references do not resolve stops the boot the same way. Each year is assembled with the instruments its own lock names, so one year's Act cannot be
 * cited for another's law.
 */
public final class ShippedRulePacks implements RulePackProvider {

    private final Map<TaxYearId, RulePack> packs;
    private final Map<TaxYearId, Map<RuleId, String>> ruleChecksums;

    private final Map<TaxYearId, RulePack> gainsOnlyPacks;

    private final Map<TaxYearId, RulePack> aheadPacks;

    private ShippedRulePacks(Map<TaxYearId, RulePack> packs, Map<TaxYearId, Map<RuleId, String>> ruleChecksums,
            Map<TaxYearId, RulePack> gainsOnlyPacks, Map<TaxYearId, RulePack> aheadPacks) {
        this.packs = Map.copyOf(packs);
        this.gainsOnlyPacks = Map.copyOf(gainsOnlyPacks);
        this.aheadPacks = Map.copyOf(aheadPacks);
        this.ruleChecksums = Map.copyOf(ruleChecksums);
    }

    /**
     * Compiles, verifies and validates every year in {@code years}, or refuses them all.
     *
     * @param root the classpath directory holding {@code timeline/} and each year's lock
     * @param years the years shipped; declared rather than scanned, as {@link ClasspathRulePackProvider} explains
     */
    public static ShippedRulePacks compile(String root, Set<TaxYearId> years) {
        if (years.isEmpty()) {
            throw new IllegalArgumentException("An application shipping no tax years cannot compute anything");
        }
        Map<TaxYearId, RulePack> packs = new HashMap<>();
        Map<TaxYearId, Map<RuleId, String>> ruleChecksums = new HashMap<>();
        for (TaxYearId year : years) {
            RulePackLock lock = ClasspathRulePackProvider.lock(root, year);
            JsonPackAssembler assembler = new JsonPackAssembler(lock.instruments());
            RulePack pack = new ClasspathRulePackProvider(root, Set.of(year), assembler).load(year);
            PackValidator.validate(pack);
            packs.put(year, pack);
            ruleChecksums.put(year, lock.ruleChecksums());
        }
        return new ShippedRulePacks(packs, ruleChecksums, Map.of(), Map.of());
    }

    /**
     * These packs with {@code years} beside them for capital gains only, each verified against its lock and holding what
     * a gain needs (W-636).
     *
     * @param gainsRuleSets the rule sets the capital-gains step reads: such a year holds rows of these and no others
     */
    public ShippedRulePacks withGainsOnly(String root, Set<TaxYearId> years, Set<RuleSetId> gainsRuleSets) {
        Map<TaxYearId, RulePack> gainsOnly = new HashMap<>();
        for (TaxYearId year : years) {
            if (packs.containsKey(year)) {
                throw new PackValidationException(year.label() + " ships whole, so it cannot ship for capital gains only");
            }
            JsonPackAssembler assembler = new JsonPackAssembler(ClasspathRulePackProvider.lock(root, year).instruments());
            RulePack pack = new ClasspathRulePackProvider(root, Set.of(year), assembler).loadGainsOnly(year);
            PackValidator.validateGainsOnly(pack, gainsRuleSets);
            gainsOnly.put(year, pack);
        }
        return new ShippedRulePacks(packs, ruleChecksums, gainsOnly, aheadPacks);
    }

    /** These packs with the year after the last one shipped ready beside them, for {@link #withYearAhead} alone (W-963). */
    public ShippedRulePacks withLawCarriedAhead(String root) {
        TaxYearId last = TaxYearId.of(packs.keySet().stream().mapToInt(TaxYearId::startYear).max().orElseThrow());
        TaxYearId ahead = TaxYearId.of(last.startYear() + 1);
        JsonPackAssembler assembler = new JsonPackAssembler(ClasspathRulePackProvider.lock(root, last).instruments());
        RulePack pack = new ClasspathRulePackProvider(root, Set.of(last), assembler).loadAhead(last, ahead);
        PackValidator.validate(pack);
        return new ShippedRulePacks(packs, ruleChecksums, gainsOnlyPacks, Map.of(ahead, pack));
    }

    @Override
    public RulePackProvider withYearAhead() {
        Map<TaxYearId, RulePack> all = new HashMap<>(packs);
        all.putAll(aheadPacks);
        return new ShippedRulePacks(all, ruleChecksums, gainsOnlyPacks, Map.of());
    }

    @Override
    public Set<TaxYearId> gainsOnlyYears() {
        return gainsOnlyPacks.keySet();
    }

    @Override
    public RulePack loadForGains(TaxYearId year) {
        RulePack gainsOnly = year == null ? null : gainsOnlyPacks.get(year);
        return gainsOnly == null ? load(year) : gainsOnly;
    }

    @Override
    public Set<TaxYearId> availableYears() {
        return packs.keySet();
    }

    @Override
    public RulePack load(TaxYearId year) {
        if (year == null || !packs.containsKey(year)) {
            throw new PackValidationException("No pack for " + year + "; the application ships "
                    + new TreeSet<>(packs.keySet().stream().map(TaxYearId::label).toList()));
        }
        return packs.get(year);
    }

    @Override
    public Map<RuleId, String> ruleChecksums(TaxYearId year) {
        if (!ruleChecksums.containsKey(year)) {
            throw new PackValidationException("No pack for " + year);
        }
        return ruleChecksums.get(year);
    }
}
