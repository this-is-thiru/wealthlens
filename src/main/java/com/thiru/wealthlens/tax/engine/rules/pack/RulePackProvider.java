package com.thiru.wealthlens.tax.engine.rules.pack;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.Map;
import java.util.Set;

/**
 * Where rule packs come from.
 *
 * <p>An SPI so that a future source — a signed remote pack, say — is a new class rather than a
 * change here. {@link ClasspathRulePackProvider} compiles a year from the
 * classpath; {@link ShippedRulePacks} holds what the application
 * compiled at startup (D-210). There is deliberately no
 * database-backed provider and no administrative write path: a pack is an immutable, reviewed,
 * checksummed artefact, and a pack that can be edited in production is one nobody can reproduce a
 * computation from ({@code D-IMMUTABLE}).
 *
 * <p><b>Validation is not here.</b> {@code 07-architecture.md} X2.4 put a {@code validate} method on
 * this interface; it lives in the pack validator instead. A provider's job is to source packs, and
 * every provider validating independently is how two providers come to disagree about what a valid
 * pack is.
 */
public interface RulePackProvider {

    /** Which tax years this source can supply. */
    Set<TaxYearId> availableYears();

    /**
     * Each rule's checksum in the year's verified lock: what tells a stored computation which of the rules it read have changed
     * since (W-138, {@code 13-edge-cases.md} R-8).
     *
     * @throws PackValidationException if this source has no such year
     */
    Map<RuleId, String> ruleChecksums(TaxYearId year);

    /**
     * The pack for a year.
     *
     * <p><b>Throws rather than returning a partial pack.</b> Half a pack computes half a tax bill
     * and says nothing about the other half.
     *
     * @throws PackValidationException if the pack is absent,
     *     malformed, or does not match the checksums its own manifest declares
     */
    RulePack load(TaxYearId year);

    /**
     * The same packs with the year after the last one shipped beside them, on the law on file (W-963): an estimate until that year's
     * Finance Act, so nothing but a comparison across years may ask for it.
     */
    default RulePackProvider withYearAhead() {
        return this;
    }

    /** The years held for capital gains only, none of them in {@link #availableYears} (W-636). */
    default Set<TaxYearId> gainsOnlyYears() {
        return Set.of();
    }

    /**
     * The pack to read a year's gains and terms from: a whole year's, or a gains-only year's.
     *
     * @throws PackValidationException if this source has neither
     */
    default RulePack loadForGains(TaxYearId year) {
        return load(year);
    }
}
