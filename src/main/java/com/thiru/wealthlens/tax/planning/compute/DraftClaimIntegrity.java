package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.compute.DraftDocumentChecklist.Outstanding;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * For each claim in a draft that the person's evidence bears on, the amount the law allows on the facts, the amount the
 * documents held support today, and what would close the difference (PRD F23; {@code DR 12} C2, C7; W-119c): rupees the
 * engine computed, never a judgement of risk. Computed on every request and stored nowhere.
 *
 * @param asOf the day it was computed on
 * @param regime the regime computed: the draft's election, or the year's default where none is made
 * @param revision the draft revision it read
 * @param rows each claim evidence bears on, by rule id
 * @param notIncluded what these rows do not yet say
 */
public record DraftClaimIntegrity(LocalDate asOf, String regime, int revision, List<Row> rows, List<String> notIncluded) {

    public DraftClaimIntegrity {
        rows = List.copyOf(rows);
        notIncluded = List.copyOf(notIncluded);
    }

    /**
     * One claim.
     *
     * @param rule the rule whose lines move with what is evidenced
     * @param plainName what a page calls that rule (W-813)
     * @param allowed what its lines hold as the draft stands
     * @param evidenced what they hold with every evidenced figure cut to what is held
     * @param gap {@code allowed} less {@code evidenced}; below nil where another claim takes over when evidence is cut
     * @param limitedBy what bound the evidenced figure, as the engine names it
     * @param standing how far it is evidenced (W-847)
     * @param missing each kind of proof not yet held, and how much of it; empty unless the row is not yet evidenced
     * @param unsupportedTenancies on a rent row, where the law asks for the landlord's particulars, each tenancy without them
     * @param says what the row means and what would close it, in the year's words
     */
    public record Row(String rule, String plainName, Money allowed, Money evidenced, Money gap, Optional<String> limitedBy,
            Standing standing, List<MissingProof> missing, List<UnsupportedTenancy> unsupportedTenancies, List<String> says) {

        public Row {
            missing = List.copyOf(missing);
            unsupportedTenancies = List.copyOf(unsupportedTenancies);
            says = List.copyOf(says);
        }
    }

    /** How far a claim is evidenced (W-847). */
    public enum Standing {
        FULLY_EVIDENCED,
        NOT_YET_EVIDENCED,
        /** Larger with less evidence held, because another claim takes over where evidence is missing. */
        RISES_WITH_LESS_EVIDENCE
    }

    /** Proof of one kind not yet held: months of rent, or rupees. */
    public record MissingProof(EvidenceKind kind, Outstanding outstanding) {
    }

    /**
     * A rented tenancy whose landlords' particulars are not all on file.
     *
     * @param tenancyId the id the draft gives it
     * @param from the day it was occupied from
     * @param to the day it was occupied until, the year's end where none is stated
     * @param location the place entered for it, a code of the year's HRA table or {@code ANY_OTHER_PLACE} (W-931)
     */
    public record UnsupportedTenancy(String tenancyId, LocalDate from, LocalDate to, LandlordGap gap, String location) {
    }

    /** What a tenancy lacks. */
    public enum LandlordGap {
        /** No landlord is linked to it. */
        NOT_LINKED,
        /** A landlord linked to it lacks a name, an address or a PAN. */
        PARTICULARS_NOT_ON_FILE
    }
}
