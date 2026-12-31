package com.thiru.wealthlens.tax.engine.rules.catalogue;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import java.util.List;
import java.util.Optional;

/**
 * How one deduction or exemption is claimed ({@code DR 22}; W-117a, D-699): the gap between a figure the engine can
 * compute and a person knowing whether to write to their employer, wait, or claim it in the return.
 *
 * @param rule the pack rule the entry is for, and whose presence in a year keeps the entry in that year's pack
 * @param covers the other rules the entry speaks for, where one claim is several rules (W-117b C1a); a catalogue
 *     names a rule, as lead or covered, in one entry only
 * @param allowedBy the rules that allow the claim's amount, where that is not the entry's own rule alone (W-766); empty where it is
 * @param section the section catalogue entry that names and summarises it, by key
 * @param channel how the claim reaches the computed tax
 * @param chapterViiiPart the Part of Chapter VIII its section sits in, for a deduction under that Chapter
 * @param ifMissingFromForm16 what the claim's absence from the employer's certificate means
 * @param basis where the law puts it on that channel
 * @param guidance what the person does
 * @param moneyUse what paying the sum does with the money, where a plan may offer paying it as a step (W-940)
 */
public record ClaimCatalogueEntry(RuleId rule, List<RuleId> covers, List<RuleId> allowedBy, String section,
        ClaimChannel channel, Optional<ChapterViiiPart> chapterViiiPart, AbsenceFromForm16 ifMissingFromForm16, ClaimBasis basis,
        ClaimGuidance guidance, Optional<MoneyUse> moneyUse) {

    public ClaimCatalogueEntry {
        if (rule == null || covers == null || allowedBy == null || section == null || section.isBlank() || channel == null || chapterViiiPart == null
                || ifMissingFromForm16 == null || basis == null || guidance == null || moneyUse == null) {
            throw new IllegalArgumentException("A claim catalogue entry needs a rule, covers and allowedBy (an empty list for none), a section, a channel, a"
                    + " chapterViiiPart (Optional.empty() outside Chapter VIII), ifMissingFromForm16, a basis, guidance and a moneyUse (Optional.empty() for none)");
        }
        covers = List.copyOf(covers);
        allowedBy = List.copyOf(allowedBy);
        requireLateReturnWarningInPartCOnly(rule, chapterViiiPart, guidance);
    }

    private static void requireLateReturnWarningInPartCOnly(RuleId rule, Optional<ChapterViiiPart> chapterViiiPart,
            ClaimGuidance guidance) {
        boolean warns = guidance.steps().stream().anyMatch(ClaimStep::warnsOfLateReturnBar);
        boolean partC = chapterViiiPart.filter(ChapterViiiPart.C::equals).isPresent();
        if (partC && !warns) {
            throw new IllegalArgumentException("I24 — " + rule + " is in Part C of Chapter VIII, so one of its steps must"
                    + " warn that a late return loses the deduction");
        }
        if (!partC && warns) {
            throw new IllegalArgumentException("I24 — " + rule + " is not in Part C of Chapter VIII, so no step of it may"
                    + " warn of the late-return bar, which reaches Part C only");
        }
    }
}
