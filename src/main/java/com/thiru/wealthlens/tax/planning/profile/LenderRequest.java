package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.dto.NoteLength;

/**
 * What a client sends to create or replace a {@link Lender}.
 *
 * @param pan left out or blank, the PAN on file stays (W-740)
 * @param removePan true to remove the PAN on file
 */
public record LenderRequest(@NameLength String name, @NoteLength String address, String pan, LenderKind kind, Boolean removePan) implements ProfileReferenceRequest<Lender> {

    @Override
    public Lender applyTo(Lender record) {
        ProfileFacts.requireName(name);
        ProfileFacts.require(kind, "kind", "A lender needs a kind");
        record.setName(name);
        record.setAddress(address);
        record.setPan(ProfileFacts.panToStore(pan, removePan, record.getPan()));
        record.setKind(kind);
        return record;
    }
}
