package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;

/**
 * What a client sends to create or replace a {@link Landlord}.
 *
 * @param pan left out or blank, the PAN on file stays (W-740)
 * @param removePan true to remove the PAN on file
 */
public record LandlordRequest(@NameLength String name, @NoteLength String address, String pan, FamilySnapshot.Relationship relationshipToTaxpayer, Boolean removePan) implements ProfileReferenceRequest<Landlord> {

    @Override
    public Landlord applyTo(Landlord record) {
        ProfileFacts.requireName(name);
        record.setName(name);
        record.setAddress(address);
        record.setPan(ProfileFacts.panToStore(pan, removePan, record.getPan()));
        record.setRelationshipToTaxpayer(relationshipToTaxpayer);
        return record;
    }
}
