package com.thiru.wealthlens.tax.engine.config;

import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Compiles the shipped rule packs as the application starts (D-210), so a timeline that no longer matches its
 * lock, a pack whose references do not resolve (W-393c), or a form cell naming what the engine never produces
 * (W-489a3), stops the boot rather than failing a request — packs are compiled at startup only, never on a request
 * path ({@code 02-TECH-SPEC.md} T4; {@code DR 07} X2).
 *
 * <p>The bean is internal to {@code tax.engine}: other modules reach the engine through {@code api}'s
 * {@code TaxLaw}, which holds the packs, never the packs themselves (D-048).
 */
@Configuration
public class TaxEngineConfig {

    /**
     * The classpath directory of the shipped packs. Its {@code shipped-years.json} declares the years, rather than
     * a scan finding them: a year that silently fails to appear is worse than one that fails to load. A test ties
     * the manifest to the locks shipped (D-268).
     */
    static final String ROOT = "rulepacks";

    @Bean
    public ShippedRulePacks shippedRulePacks() {
        ShippedRulePacks packs = ShippedRulePacks.compile(ROOT, ClasspathRulePackProvider.shippedYears(ROOT))
                .withGainsOnly(ROOT, ClasspathRulePackProvider.gainsOnlyYears(ROOT), new CapitalGainsNode().ruleSets())
                .withLawCarriedAhead(ROOT);
        packs.availableYears().forEach(year -> FormCellVocabulary.check(packs.load(year)));
        return packs;
    }
}
