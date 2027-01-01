package com.thiru.wealthlens.tax.engine.rules.timeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Each consecutive pair of shipped years against its committed review file (W-139, C1a): a change to the law fails here until
 * the file is rewritten and read, in the same commit. {@code -Dpack.review.write=true} rewrites it.
 */
class PackReviewTest {

    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");
    private static final Path REVIEWS = Path.of("docs/taxplanning-build/reviews");

    @Test
    void render_whenTheShippedYearsAreCompiled_matchesEachCommittedReviewFile() throws IOException {
        // Given
        Timeline timeline = TimelineReader.read(TIMELINE);
        List<TaxYearId> years = ClasspathRulePackProvider.shippedYears("rulepacks").stream()
                .sorted(Comparator.comparingInt(TaxYearId::startYear)).toList();
        boolean write = Boolean.getBoolean("pack.review.write");

        for (int i = 1; i < years.size(); i++) {
            // When
            String review = PackReview.render(RulePackCompiler.compile(timeline, years.get(i - 1)),
                    RulePackCompiler.compile(timeline, years.get(i)));
            Path file = REVIEWS.resolve(PackReview.fileName(years.get(i - 1), years.get(i)));
            if (write) {
                Files.writeString(file, review);
            }

            // Then
            assertThat(file).as("%s is missing or stale: rerun with -Dpack.review.write=true and read the change", file)
                    .exists();
            assertThat(Files.readString(file))
                    .as("%s is stale: rerun with -Dpack.review.write=true and read the change", file).isEqualTo(review);
        }
    }

    private static String shippedReview() {
        Timeline timeline = TimelineReader.read(TIMELINE);
        return PackReview.render(RulePackCompiler.compile(timeline, new TaxYearId(2025)),
                RulePackCompiler.compile(timeline, new TaxYearId(2026)));
    }

    private static String section(String review, String heading) {
        int start = review.indexOf("\n## " + heading);
        int end = review.indexOf("\n## ", start + 1);
        return review.substring(start, end < 0 ? review.length() : end);
    }

    @Test
    void render_whenTheShippedYearsAreCompared_splitsTheirSuccessionsIntoThirtyNineLawChangesAndTwoHundredTwentyThreeResourced() {
        // When — the counts a script over every rule file found (docs/modules/taxengine.md §11, W-139a), and INT-REFUND's two versions, which
        // state the same rate and share and differ only in instrument and source (W-112b); W-437b adds one law change (CG-GOLD-BOND-REDEMPTION, FA 2026
        // s.43 adds two conditions) and two re-sourced rows (CG-TERM-GOLD-BOND-LISTED, CG-TERM-GOLD-BOND-OTHER); W-437c three re-sourced rows (CG-TERM-BOND-LISTED,
        // -UNLISTED, -MARKET-LINKED: the same law in both years); W-088i3 one (CG-CHARGEBACK-RESIDENTIAL-HOUSE: the same periods in
        // 1961 s.54F(2), (3) and 2025 s.86(6), (7)); W-453c one law change (CG-COST-PREVIOUS-OWNER: the 2025 Act lists no
        // dissolution) and one re-sourced row in its place (CG-COST-LIQUIDATION-VALUE); W-454b2 one law change
        // (TDS-SALARY-LOWERING-PARTICULARS: the 2025 Act's s.392(4)(b) leaves out the arrears relief); W-454d one re-sourced
        // row (TDS-SALARY-EVIDENCED-CLAIMS: r.26C(2) and r.205(2) list the same four claims); W-462 one (TDS-START-UP-DEFERRAL:
        // 1961's forty-eight months from the assessment year's end and the 2025 Act's sixty from the tax year's are the same day);
        // W-586d one (CG-COST-GRANDFATHER: 1961 s.55(2)(ac) and 2025 s.90(7), (8) give the same date, cut-off and formula); W-089d one
        // (OS-TAX-DEDUCTED: 1961 s.198 and 2025 s.396(a) both count the tax deducted as income received); W-448 four (BUS-SPECULATION and the three
        // BUS-CHARGE rows: 1961 ss.28, 36, 37, 43 and 2025 ss.26, 32, 34, 66 say the same of intraday trades); W-620 one law change
        // (SETOFF-CARRIED-SPECULATION: from 2026-27 the 2025 Act's s.536(2)(m) carries the older losses too); W-460 four re-sourced rows
        // (RET-PF-BALANCE-SERVICE, -BEYOND-CONTROL, -MOVED and RET-PF-DEDUCTION-EPF: 1961 Fourth Schedule Part A r.8, s.192A and 2025
        // Schedule XI Part A para 8, s.392(7) say the same); W-628 one (RETURN-DUE-DATE: the Finance Act, 2026 ss.5 and 66 put the same
        // Table in both Acts), which W-629 moves to the law changes: 1961 s.139(1), (4) and 2025 s.263(1), (4) are different kinds of return,
        // and only 2025-26's late one has a form; W-631 one law change (FEE-REVISED-RETURN: the same fee, but 1961 s.234-I counts its
        // nine months from another day, so only that year's row carries a reading); W-622a one law change (SETOFF-CARRIED-BUSINESS: s.536(2)(m)
        // carries the older losses too) and two re-sourced rows (BUS-DERIVATIVE, SETOFF-BUSINESS: the same law in both Acts);
        // W-638 one re-sourced row (CG-TERM-UNIT-OTHER-LISTED: 1961 s.2(42A) and 2025 s.2(101)(b)(i) both give twelve months); W-968 one
        // (GIFT-GIVER-TAXED: 1961 s.64(1)(iv), (vi) and 2025 s.99(1)(a)(ii), (b) name the same two relations and date)
        // W-968b and W-968c add two re-sourced rows for the same exemption and age in both years.
        String review = shippedReview();

        // Then
        assertThat(review).contains("## Law changed at the boundary — 39 version(s)",
                "## Re-sourced only — 225 version(s)");
        assertThat(section(review, "Law changed").lines().filter(line -> line.startsWith("- `")).count()).isEqualTo(39);
    }

    @Test
    void render_whenARuleIsLawChanged_showsTheLeafAndItsInstrumentAndAResourcedRuleOnlyByName() {
        // When
        String review = shippedReview();

        // Then — PERQ-LOAN-PETTY's 2026 version, read in its rule file: cap.amount 20000 → 200000, Rules 2026 r.15(5)
        assertThat(section(review, "Law changed")).contains("`PERQ-LOAN-PETTY` 2025-04-01 → 2026-04-01: ",
                "`cap.amount` 20000 → 200000", "introduced by: Income-tax Rules, 2026, G.S.R. 198(E), rule 15(5)");
        // ADV-INSTALMENTS: both versions state the same law, only validity, introducedBy and provenance differ
        assertThat(section(review, "Re-sourced only")).contains("`ADV-INSTALMENTS`");
        assertThat(section(review, "Law changed")).doesNotContain("ADV-INSTALMENTS");
        assertThat(section(review, "Other changes")).doesNotContain("ADV-INSTALMENTS");
    }
}
