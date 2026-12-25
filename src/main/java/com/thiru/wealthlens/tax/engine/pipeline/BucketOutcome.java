package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Term;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What the engine decided for one capital-gains bucket, typed, beside the trace (W-109a, D-410): the trace's lines name no bucket
 * and hold the term in a display string. Exactly one of {@code term} and {@code leftOutBy} is present.
 *
 * @param facts the bucket
 * @param gain the consideration less the costs and the charges a row deducts, before any exemption
 * @param charges each charge and where the rows put it
 * @param term the term decided, and the row and months that decided it
 * @param leftOutBy the row that left it to another head
 * @param consideration the full value of the consideration (W-093a, D-658)
 * @param costOfAcquisition the cost, with the charges a row classes as cost of acquisition
 * @param costOfImprovement the improvements a row deducts, unindexed (W-088g7); nil where there are none
 * @param transferExpenditure the charges a row classes as expenditure on the transfer — so the consideration less
 *     these three is the gain
 * @param part the capital-gains part the bucket's gain went to; empty for a bucket left out
 * @param saleValue what the sale fetched, beside the stamp duty value compared with it (W-634)
 * @param exemption the part of the gain a reinvestment takes out of the charge; nil where none does (W-634)
 * @param indexed the working of the cap on the tax, as Schedule CG asks for it; empty for a sale the cap does not reach (W-635)
 * @param gainBeforeIndexing the gain before indexation, where {@code gain} is measured with the indexed cost (W-645)
 * @param gainOnceIndexed the gain measured with the indexed cost, before any exemption, where {@code gain} is not and the Act compares
 *     the two (W-647)
 */
public record BucketOutcome(BucketFacts facts, Money gain, List<ChargeOutcome> charges, Optional<TermDecision> term,
        Optional<RuleId> leftOutBy, Money consideration, Money costOfAcquisition, Money costOfImprovement,
        Money transferExpenditure,
        Optional<CapitalGainsPart> part, SaleValue saleValue, Money exemption, Optional<IndexedMeasure> indexed,
        Optional<Money> gainBeforeIndexing, Optional<Money> gainOnceIndexed) {

    public BucketOutcome {
        if (Stream.of(consideration, costOfAcquisition, costOfImprovement, transferExpenditure, part, saleValue, exemption, indexed,
                        gainBeforeIndexing, gainOnceIndexed)
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("A bucket's outcome states its consideration, costs and expenditure, its part or"
                    + " none, its sale value, its exemption, its indexed measure or none and its gain before"
                    + " and once indexed or none");
        }
        if (facts == null || gain == null || charges == null || term == null || leftOutBy == null || term.isPresent() == leftOutBy.isPresent()) {
            throw new IllegalArgumentException("A bucket's outcome names its facts and gain, and either its term or the row"
                    + " that left it out, not both");
        }
    }

    /**
     * What a sale fetched and the value {@code RS-CG-FULL-VALUE}'s row compared with it.
     *
     * @param received the consideration received or receivable
     * @param stampDutyValue the stamp duty value compared, the agreement's where that is the one taken; empty where none was
     */
    public record SaleValue(Money received, Optional<Money> stampDutyValue) {

        public SaleValue {
            if (received == null || stampDutyValue == null) {
                throw new IllegalArgumentException("A sale value states what was received, and the stamp duty value or none");
            }
        }
    }

    /**
     * The gain with indexed cost and the two taxes the cap compares, worked out as Schedule CG B1 states them: before any loss,
     * and with the whole exemption taken off the indexed gain. The tax charged takes the exemption in proportion (D-1208) and
     * compares after losses (D-431), so the two can differ.
     *
     * @param costOfAcquisition the cost of acquisition, indexed
     * @param costOfImprovement the improvements, each indexed from its own year
     * @param gainAfterExemption the indexed gain less the exemption, nil where the exemption is more
     * @param taxOnGain the tax on the gain after the exemption
     * @param taxOnIndexedGain the tax on {@code gainAfterExemption} at the rate for an indexed gain
     */
    public record IndexedMeasure(Money costOfAcquisition, Money costOfImprovement, Money gainAfterExemption, Money taxOnGain,
            Money taxOnIndexedGain) {

        public IndexedMeasure {
            if (Stream.of(costOfAcquisition, costOfImprovement, gainAfterExemption, taxOnGain, taxOnIndexedGain)
                    .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("An indexed measure states both costs, the gain and both taxes");
            }
        }

        /** The tax the cap leaves out: what the first tax is above the second, or nil. */
        public Money excessTax() {
            return taxOnGain.minus(taxOnIndexedGain).floorAtZero();
        }
    }

    /**
     * One charge and where it stands in computing the gain.
     *
     * @param side acquisition or transfer
     * @param code its code
     * @param amount what it was
     * @param limb the {@code RS-CG-CHARGE} row's limb, by name
     */
    public record ChargeOutcome(String side, String code, Money amount, String limb) {
    }

    /**
     * A term and how it was decided.
     *
     * @param term long or short
     * @param row the {@code RS-CG-TERM} row the bucket met
     * @param months the row's holding period, as read; empty where the row deems the asset short-term whatever its holding
     *     (1961 s.50AA; 2025 s.76; W-437a2)
     */
    public record TermDecision(Term term, RuleId row, Optional<Integer> months) {

        public TermDecision {
            if (term == null || row == null || months == null) {
                throw new IllegalArgumentException("A term decision names its term, its row and its months or none");
            }
        }
    }
}
