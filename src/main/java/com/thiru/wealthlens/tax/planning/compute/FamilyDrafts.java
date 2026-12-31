package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.profile.AssesseeKind;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import com.thiru.wealthlens.tax.planning.workspace.DraftService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Checks the whole family before any part of a comparison can be tried. */
@Component
@RequiredArgsConstructor
class FamilyDrafts {
    private final DraftService draftService;
    private final TaxProfileService taxProfileService;

    List<Member> read(String email, List<String> drafts) {
        List<Member> members = drafts.stream().map(draftId -> member(email, draftId)).toList();
        requireOnePerPersonInOneYear(members);
        return members;
    }

    /** A person and the draft their year is read from. */
    record Member(DraftService.OwnedDraft owned, TaxpayerProfile profile) {

        TaxYearId year() {
            return TaxYearId.of(owned.draft().getTaxYearStart());
        }
    }

    private Member member(String email, String draftId) {
        DraftService.OwnedDraft owned = draftService.ownedDraft(email, draftId);
        return new Member(owned, taxProfileService.owned(email, owned.draft().getProfileId()));
    }

    private static void requireOnePerPersonInOneYear(List<Member> members) {
        if (members.stream().map(member -> member.profile().getId()).distinct().count() < members.size()) {
            throw new BadRequestException("Give one draft for each person; two of these are the same person's");
        }
        if (members.stream().map(Member::year).distinct().count() > 1) {
            throw new BadRequestException("Every draft must be of the same tax year");
        }
        members.stream().filter(member -> member.profile().getKind() != AssesseeKind.INDIVIDUAL).findFirst().ifPresent(member -> {
            throw new BadRequestException(member.profile().getName() + " is not a person; a Hindu undivided family's year is read on its own");
        });
    }
}
