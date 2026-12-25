package com.thiru.wealthlens.tax.planning.profile;

/** A record that belongs to one taxpayer profile. */
interface ProfileScoped {

    String getId();

    void setId(String id);

    String getProfileId();

    void setProfileId(String profileId);
}
