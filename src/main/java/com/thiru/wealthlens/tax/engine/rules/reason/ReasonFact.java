package com.thiru.wealthlens.tax.engine.rules.reason;

import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import java.time.LocalDate;

/**
 * One fact a {@link Reason} carries, typed so the renderer can put it into words: a regime through the content's term
 * for it (W-327a, D-678), a figure in Indian notation and a share as a percentage (W-327a1, D-679), a count and a tax
 * year (W-327b1, D-681). A kind is added with the first reason that needs it.
 */
public sealed interface ReasonFact {

    /** A regime, named in words by the content's {@code terms.regime}. */
    record RegimeFact(RegimeCode regime) implements ReasonFact {

        public RegimeFact {
            if (regime == null) {
                throw new IllegalArgumentException("A regime fact must name its regime");
            }
        }
    }

    /** A figure, written in Indian notation. */
    record MoneyFact(Money amount) implements ReasonFact {

        public MoneyFact {
            if (amount == null) {
                throw new IllegalArgumentException("A money fact must carry its amount");
            }
        }
    }

    /** A count, written as a number (W-327b1, D-681). */
    record CountFact(int count) implements ReasonFact {

        public CountFact {
            if (count < 0) {
                throw new IllegalArgumentException("A count fact may not be negative, but was " + count);
            }
        }
    }

    /** A tax year, written as its label, such as 2021-22 (W-327b1, D-681). */
    record TaxYearFact(TaxYearId taxYear) implements ReasonFact {

        public TaxYearFact {
            if (taxYear == null) {
                throw new IllegalArgumentException("A tax-year fact must name its year");
            }
        }
    }

    /** A head of income, named in words by the content's {@code terms.head} (W-327d1, D-687). */
    record HeadFact(HeadCode head) implements ReasonFact {

        public HeadFact {
            if (head == null) {
                throw new IllegalArgumentException("A head fact must name its head");
            }
        }
    }

    /** A capital-gains part, named in words by the content's {@code terms.capitalGainsPart} (W-327d1, D-687). */
    record PartFact(CapitalGainsPart part) implements ReasonFact {

        public PartFact {
            if (part == null) {
                throw new IllegalArgumentException("A part fact must name its part");
            }
        }
    }

    /** A calendar date, written as day, month in words and year, such as 2 June 2025 (W-327d2, D-688). */
    record DateFact(LocalDate date) implements ReasonFact {
        public DateFact {
            if (date == null) {
                throw new IllegalArgumentException("A date fact must carry its date");
            }
        }
    }

    /**
     * A side's STT state as a row of {@code RS-STT-CHARGEABLE} names it, worded by the content's {@code terms.sttState}
     * (W-327d2, D-688). A code, not an enum: a later state is new data (D-298).
     */
    record SttStateFact(String state) implements ReasonFact {
        public SttStateFact {
            if (state == null || state.isBlank()) {
                throw new IllegalArgumentException("An STT-state fact must name its state");
            }
        }
    }

    /** A share, written as a percentage. */
    record ShareFact(Rate share) implements ReasonFact {

        public ShareFact {
            if (share == null) {
                throw new IllegalArgumentException("A share fact must carry its share");
            }
        }
    }
}
