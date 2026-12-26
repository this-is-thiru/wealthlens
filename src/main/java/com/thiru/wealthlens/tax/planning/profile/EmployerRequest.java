package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.tax.planning.enums.EmployerType;

/**
 * What a client sends to create or replace a {@link Employer}.
 *
 * @param pan left out or blank, the PAN on file stays (W-740)
 * @param removePan true to remove the PAN on file
 */
public record EmployerRequest(String name, String tan, String pan, EmployerType type, String address, Boolean removePan) implements ProfileReferenceRequest<Employer> {

    @Override
    public Employer applyTo(Employer record) {
        ProfileFacts.requireName(name);
        new Tan(tan);
        ProfileFacts.require(type, "An employer needs a type");
        record.setName(name);
        record.setTan(tan);
        record.setPan(ProfileFacts.panToStore(pan, removePan, record.getPan()));
        record.setType(type);
        record.setAddress(address);
        return record;
    }
}
