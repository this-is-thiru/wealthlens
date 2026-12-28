package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Whether a profile's drafts, archived ones included, still name one of the people it refers to, asked before that record is
 * deleted (W-748). A draft names family members, landlords and lenders; it names no employer or bank account.
 */
@Component
@RequiredArgsConstructor
public class DraftReferences {

    private final FilingDraftRepository drafts;
    private final DraftRevisionRepository revisions;

    /** @throws BadRequestException naming the first draft that names the landlord */
    public void requireNoneNamesLandlord(String profileId, String landlordId) {
        requireNone(profileId, "landlord", draft -> DraftInputs.of(draft).thirdParties().landlordIds().contains(landlordId));
    }

    /** @throws BadRequestException naming the first draft that names the lender */
    public void requireNoneNamesLender(String profileId, String lenderId) {
        requireNone(profileId, "lender", draft -> DraftInputs.of(draft).thirdParties().lenderIds().contains(lenderId));
    }

    /**
     * Refuses too where a draft or one of its versions, stored before W-503, names any member by position: deleting one member
     * would make it name another.
     *
     * @throws BadRequestException naming the first such draft
     */
    public void requireNoneNamesFamilyMember(String profileId, String memberId) {
        requireNone(profileId, "family member", draft -> FamilyLinks.name(DraftInputsMapper.tree(draft.getInputsJson()), memberId));
        drafts.findByProfileId(profileId).stream().filter(this::namesFamilyByPosition).findFirst().ifPresent(draft -> {
            throw ReferenceRefusal.of(ReferenceRefusal.Reason.NAMED_BY_PLACE, draft, "The draft " + described(draft) + " or one of its earlier versions names family members by their"
                    + " place in the list, so deleting one would make it name another; the family member is kept");
        });
    }

    private boolean namesFamilyByPosition(FilingDraft draft) {
        Stream<String> versions = revisions.findByDraftIdOrderByRevisionNumber(draft.getId()).stream()
                .flatMap(revision -> Stream.of(revision.getFullStateJson(), revision.getChangeSetJson()).filter(Objects::nonNull));
        return Stream.concat(Stream.of(draft.getInputsJson()), versions).map(DraftInputsMapper::tree).anyMatch(FamilyLinks::anyByPosition);
    }

    private void requireNone(String profileId, String kind, Predicate<FilingDraft> names) {
        drafts.findByProfileId(profileId).stream().filter(names).findFirst().ifPresent(draft -> {
            throw ReferenceRefusal.of(ReferenceRefusal.Reason.NAMED_BY_A_RETURN, draft, "The draft " + described(draft) + " names this " + kind + ", so the " + kind + " is kept");
        });
    }

    private static String described(FilingDraft draft) {
        return "\"" + draft.getLabel() + "\" for " + TaxYearId.of(draft.getTaxYearStart()).label();
    }
}
