package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.dto.NoteLength;
import com.thiru.wealthlens.tax.planning.enums.EmployerType;

/**
 * What a client sends to create or replace a {@link Employer}.
 *
 * @param tan left out or blank, the TAN on file stays: it is only ever shown masked, so a form cannot send it back (W-760)
 * @param pan left out or blank, the PAN on file stays (W-740)
 * @param removePan true to remove the PAN on file
 */
public record EmployerRequest(@NameLength String name, String tan, String pan, EmployerType type, @NoteLength String address, Boolean removePan) implements ProfileReferenceRequest<Employer> {

    @Override
    public Employer applyTo(Employer record) {
        ProfileFacts.requireName(name);
        String tanToStore = tan == null || tan.isBlank() ? record.getTan() : tan;
        new Tan(tanToStore);
        ProfileFacts.require(type, "type", "An employer needs a type");
        record.setName(name);
        record.setTan(tanToStore);
        record.setPan(ProfileFacts.panToStore(pan, removePan, record.getPan()));
        record.setType(type);
        record.setAddress(address);
        return record;
    }
}
