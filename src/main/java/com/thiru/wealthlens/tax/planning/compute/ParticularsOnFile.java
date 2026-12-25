package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.planning.profile.Landlord;
import com.thiru.wealthlens.tax.planning.profile.LandlordRepository;
import com.thiru.wealthlens.tax.planning.profile.Lender;
import com.thiru.wealthlens.tax.planning.profile.LenderRepository;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryIds;
import com.thiru.wealthlens.tax.planning.workspace.DraftInputs;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Whether the third parties a draft names have the name, address and PAN r.205(2) asks for on file (Sl. 1 for
 * landlords, Sl. 3 for lenders), asked per tenancy and per loan from the ids each links to ({@link ThirdPartyParticulars}):
 * by the employer's cut after its cut-off (W-456), the integrity panel and the checklist (W-464).
 */
@Component
@RequiredArgsConstructor
class ParticularsOnFile {

    private final LandlordRepository landlords;
    private final LenderRepository lenders;

    /** Each tenancy's and each loan's parties as the draft links them, with whose particulars are on file. */
    ThirdPartyParticulars of(DraftInputs.ThirdParties links, DraftEntryIds.EntryIds entryIds) {
        return new ThirdPartyParticulars(links, entryIds, landlordsWithParticulars(links.landlordIds()),
                lendersWithParticulars(links.lenderIds()));
    }

    /** The ids among these whose landlord has name, address and PAN on file. */
    Set<String> landlordsWithParticulars(Collection<String> landlordIds) {
        return landlords.findAllById(landlordIds).stream().filter(landlord ->
                isGiven(landlord.getName()) && isGiven(landlord.getAddress()) && isGiven(landlord.getPan()))
                .map(Landlord::getId).collect(Collectors.toSet());
    }

    /** The ids among these whose lender has name, address and PAN on file. */
    Set<String> lendersWithParticulars(Collection<String> lenderIds) {
        return lenders.findAllById(lenderIds).stream().filter(lender ->
                isGiven(lender.getName()) && isGiven(lender.getAddress()) && isGiven(lender.getPan()))
                .map(Lender::getId).collect(Collectors.toSet());
    }

    private static boolean isGiven(String value) {
        return value != null && !value.isBlank();
    }
}
