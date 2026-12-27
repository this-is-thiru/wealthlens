package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.util.List;

/**
 * A shipped scheme (instrument) profile that does not match the one on file (W-221a, D-1380).
 *
 * <p>Seeding is idempotent by the scheme and the day its version took effect, so a profile already in the database is
 * left alone however far it has moved from the file that ships beside it. That is deliberate — an operator who corrects
 * a scheme's charges through the API must not have it overwritten on the next restart — but silence about it is not: the
 * repository and the database end up disagreeing about what a fund's redemptions cost, and nothing says so.
 *
 * <p>Reporting the difference is what keeps the two answerable. It does not say which is right: a profile corrected in
 * production is drift, and so is a profile someone edited in the repository and expected a deploy to apply. They need
 * opposite fixes, which is why a human has to look. Applying the file
 * ({@code PUT …/instrument-profiles/{stockCode}/shipped?startDate=…}) answers the drift it cleared.
 *
 * @param stockCode       the scrip in question
 * @param startDate       the day the profile's version took effect, which with the scrip is its identity
 * @param fileName        the shipped file it was compared against
 * @param differingFields the top-level fields that disagree, or a single entry saying the profile is absent from the
 *                        database entirely — a different problem, and one a seed fixes
 * @param differences     both values of each differing field (W-830); empty when the database has none
 */
public record ChargeInstrumentDrift(String stockCode, @JsonFormat(shape = JsonFormat.Shape.STRING,
        pattern = TCollectionUtil.DATE_FORMAT) LocalDate startDate, String fileName, List<String> differingFields,
        List<FieldDifference> differences) {

    static final String ABSENT = "absent from the database";

    public static ChargeInstrumentDrift absent(String stockCode, LocalDate startDate, String fileName) {
        return new ChargeInstrumentDrift(stockCode, startDate, fileName, List.of(ABSENT), List.of());
    }

    /** @param differences none when the two match */
    public static ChargeInstrumentDrift of(String stockCode, LocalDate startDate, String fileName, List<FieldDifference> differences) {
        return new ChargeInstrumentDrift(stockCode, startDate, fileName, differences.stream().map(FieldDifference::field).toList(), differences);
    }
}
