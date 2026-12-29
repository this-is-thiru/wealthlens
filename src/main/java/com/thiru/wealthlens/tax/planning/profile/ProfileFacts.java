package com.thiru.wealthlens.tax.planning.profile;

/** The checks a profile's requests share, each one sentence and none repeating an identifier. */
final class ProfileFacts {

    private ProfileFacts() {
    }

    static void requireName(String name) {
        requireName(name, "name");
    }

    /** @param field what the request calls the name */
    static void requireName(String name, String field) {
        if (name == null || name.isBlank()) {
            throw ProfileRefusal.inField(ProfileRefusal.Reason.FIELD_MISSING, field, "A name is required");
        }
    }

    /**
     * The PAN to store where one is optional (W-740): the one sent, else the one on file, which is only ever shown masked, so a form
     * cannot send it back. It goes only where {@code removePan} says so.
     *
     * @throws com.thiru.wealthlens.shared.exception.BadRequestException if a PAN is sent with its removal, or is not one
     */
    static String panToStore(String sent, Boolean removePan, String onFile) {
        boolean removes = Boolean.TRUE.equals(removePan);
        if (sent == null || sent.isBlank()) {
            return removes ? null : onFile;
        }
        if (removes) {
            throw ProfileRefusal.inField(ProfileRefusal.Reason.PAN_SENT_WITH_REMOVAL, "pan", "Send a PAN or removePan, not both");
        }
        return new Pan(sent).value();
    }

    static void require(Object fact, String field, String sentence) {
        if (fact == null) {
            throw ProfileRefusal.inField(ProfileRefusal.Reason.FIELD_MISSING, field, sentence);
        }
    }
}
