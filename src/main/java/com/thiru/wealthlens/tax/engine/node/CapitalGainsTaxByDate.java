package com.thiru.wealthlens.tax.engine.node;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.GainsTaxByDate;
import com.thiru.wealthlens.tax.engine.pipeline.NodeContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ConditionContext;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.RatesByTransferDate;
import com.thiru.wealthlens.tax.engine.rules.definition.RatesByTransferDate.Band;
import com.thiru.wealthlens.tax.engine.rules.definition.RatesByTransferDate.Basis;
import com.thiru.wealthlens.tax.engine.rules.definition.RuleDefinitions;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleSetIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.TemporallyApportionedCap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The flat-rate tax on the gains of a year whose rates changed between two of its sales (Finance (No. 2) Act, 2024 ss.29 – 31;
 * W-639). {@link CapitalGainsNode} nets a part's sales whatever their day, which one rate a part allows and two do not, so here the
 * same decided sales are netted by the bands of {@code RS-RATE-CG-BY-TRANSFER-DATE}'s row. The long-term loss is set off first, as
 * the node does, and only against the parts {@code CG-PARTS} lets it reach.
 */
public final class CapitalGainsTaxByDate {

    private static final ItemFactId ASSET = new ItemFactId("capitalgains.asset");

    private static final ItemFactId ACQUIRED_ON = new ItemFactId("capitalgains.acquired.on");

    private static final ItemFactId TRANSFERRED_ON = new ItemFactId("capitalgains.transferred.on");

    private static final ItemFactId TRANSFER_EXCHANGE = new ItemFactId("trade.transfer.exchange");

    private CapitalGainsTaxByDate() {
    }

    /** The tax; empty where the year's rates do not turn on the day of sale, so it holds no such row. */
    public static Optional<GainsTaxByDate> of(NodeContext ctx, List<BucketOutcome> outcomes) {
        return ctx.optionalRuleOf(RuleSetIds.RS_RATE_CG_BY_TRANSFER_DATE)
                .map(row -> RuleDefinitions.require(TemporallyApportionedCap.governingVersion(row, ctx.inputs().temporal()).definition(),
                        RatesByTransferDate.class, row.id()))
                .map(rates -> taxed(ctx, rates, outcomes));
    }

    private static GainsTaxByDate taxed(NodeContext ctx, RatesByTransferDate rates, List<BucketOutcome> outcomes) {
        List<Band> bands = rates.bands();
        Money[] gains = new Money[bands.size()];
        Arrays.fill(gains, Money.ZERO);
        for (BucketOutcome outcome : outcomes) {
            if (outcome.part().isEmpty()) {
                continue;
            }
            int band = bandOf(ctx, bands, outcome.part().get(), outcome.facts());
            if (bands.get(band).basis() == Basis.NOT_WORKED_OUT) {
                return new GainsTaxByDate(List.of(), Money.ZERO, Money.ZERO, Optional.of("The sale on " + outcome.facts().transferredOn()
                        + " is among \"" + bands.get(band).name() + "\", whose tax the Act limits by a second calculation not worked out"
                        + " here, so the year's tax is not shown"));
            }
            Placed placed = lesserTaxed(bands, band, outcome);
            gains[placed.band()] = gains[placed.band()].plus(placed.gain());
        }
        DeclaredCapitalGainsParts declared = DeclaredCapitalGainsParts.of(ctx);
        Money longTermLoss = lossOf(bands, gains, declared::collectsLongTerm);
        Money shortTermLoss = lossOf(bands, gains, part -> !declared.collectsLongTerm(part));
        Money longTermLeft = setOff(bands, gains, longTermLoss, declared::canAbsorbLongTermLoss);
        Money shortTermLeft = setOff(bands, gains, shortTermLoss, part -> true);
        return new GainsTaxByDate(linesOf(rates, gains), shortTermLeft, longTermLeft, Optional.empty());
    }

    /** Where a sale's gain is taxed, and the gain taxed there. */
    private record Placed(int band, Money gain) {
    }

    /**
     * The sale's gain in the band it met, or its gain before indexation in the band that one names, where the tax there is less (1961
     * s.112(1) proviso). A loss once indexed has no tax to compare, so it stays the loss the Act computes. Where the gain is not
     * indexed and the indexed one only limits its tax (s.112(1)(a) second proviso; W-647), {@link #limitedByIndexing} compares them.
     */
    private static Placed lesserTaxed(List<Band> bands, int met, BucketOutcome outcome) {
        Placed indexed = new Placed(met, outcome.gain().minus(outcome.exemption()));
        Optional<String> other = bands.get(met).beforeIndexing();
        if (other.isEmpty()) {
            return indexed;
        }
        int named = bands.stream().map(Band::name).toList().indexOf(other.get());
        if (outcome.gainOnceIndexed().isPresent()) {
            return limitedByIndexing(bands, new Placed(named, indexed.gain()),
                    new Placed(met, outcome.gainOnceIndexed().get().minus(outcome.exemption()).floorAtZero()));
        }
        if (outcome.gainBeforeIndexing().isEmpty()) {
            throw new IllegalStateException("The sale on " + outcome.facts().transferredOn() + " is among \"" + bands.get(met).name()
                    + "\", which compares its gain before and after indexation, and only one was measured");
        }
        Placed before = new Placed(named, outcome.gainBeforeIndexing().get().minus(outcome.exemption()));
        return taxOn(bands, before).isLessThan(taxOn(bands, indexed)) ? before : indexed;
    }

    /** The gain as it is, unless its tax exceeds that on the indexed gain: the excess is ignored, and no loss is made of it. */
    private static Placed limitedByIndexing(List<Band> bands, Placed gain, Placed indexed) {
        return taxOn(bands, indexed).isLessThan(taxOn(bands, gain)) ? indexed : gain;
    }

    private static Money taxOn(List<Band> bands, Placed placed) {
        return bands.get(placed.band()).percent().orElseThrow().of(placed.gain().floorAtZero());
    }

    private static int bandOf(NodeContext ctx, List<Band> bands, CapitalGainsPart part, BucketFacts facts) {
        ConditionContext about = ctx.conditions().about(new ItemFacts(Map.of(ASSET, facts.assetKind(), TRANSFER_EXCHANGE,
                facts.transferVenue().exchange().orElse("UNRECORDED")), CapitalGainsTerm.countsOf(facts),
                Map.of(ACQUIRED_ON, facts.acquiredOn(), TRANSFERRED_ON, facts.transferredOn())));
        for (int index = 0; index < bands.size(); index++) {
            Band band = bands.get(index);
            if (band.part().equals(part) && band.when().stream().allMatch(condition -> condition.holds(about))) {
                return index;
            }
        }
        throw new IllegalStateException("No band of " + RuleSetIds.RS_RATE_CG_BY_TRANSFER_DATE + " covers a sale of " + part + " ("
                + facts + ")");
    }

    /** The losses of the bands whose part {@code reads}, together; each such band is left nil. */
    private static Money lossOf(List<Band> bands, Money[] gains, Predicate<CapitalGainsPart> reads) {
        Money loss = Money.ZERO;
        for (int index = 0; index < gains.length; index++) {
            if (gains[index].isLessThan(Money.ZERO) && reads.test(bands.get(index).part())) {
                loss = loss.minus(gains[index]);
                gains[index] = Money.ZERO;
            }
        }
        return loss;
    }

    /** Takes the loss off the bands it reaches, in order, and answers what is left of it. */
    private static Money setOff(List<Band> bands, Money[] gains, Money loss, Predicate<CapitalGainsPart> reaches) {
        Money left = loss;
        for (int index = 0; index < gains.length; index++) {
            if (reaches.test(bands.get(index).part())) {
                Money taken = Money.min(gains[index], left);
                gains[index] = gains[index].minus(taken);
                left = left.minus(taken);
            }
        }
        return left;
    }

    private static List<GainsTaxByDate.Line> linesOf(RatesByTransferDate rates, Money[] gains) {
        List<GainsTaxByDate.Line> lines = new ArrayList<>();
        Money exemptLeft = rates.exemptAmount();
        for (int index = 0; index < gains.length; index++) {
            Band band = rates.bands().get(index);
            Money gain = gains[index];
            if (!gain.isGreaterThan(Money.ZERO)) {
                continue;
            }
            Money exempt = band.part().equals(rates.exemptPart()) ? Money.min(gain, exemptLeft) : Money.ZERO;
            exemptLeft = exemptLeft.minus(exempt);
            lines.add(new GainsTaxByDate.Line(band.name(), gain, exempt, band.percent(),
                    band.percent().map(rate -> rate.of(gain.minus(exempt)))));
        }
        return lines;
    }
}
