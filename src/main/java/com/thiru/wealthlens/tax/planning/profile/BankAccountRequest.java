package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.dto.NameLength;
import java.util.regex.Pattern;

/** What a client sends to create or replace a {@link BankAccount}. */
public record BankAccountRequest(@NameLength String bankName, @NameLength String ifsc, @NameLength String maskedNumber, AccountKind kind, Boolean nominatedForRefund) implements ProfileReferenceRequest<BankAccount> {

    /** Only a masked number is held ({@code DR 15} F4), whose shape F4 leaves open: the owner chose this one (W-482, D-1270). */
    private static final Pattern MASKED = Pattern.compile("[Xx*]{4,}[0-9]{0,4}");

    @Override
    public BankAccount applyTo(BankAccount record) {
        ProfileFacts.requireName(bankName, "bankName");
        ProfileFacts.require(kind, "kind", "A bank account needs a kind");
        // The refusal never quotes what was sent: a 400's message is logged, and the log masks no account number
        if (maskedNumber != null && !MASKED.matcher(maskedNumber).matches()) {
            throw ProfileRefusal.inField(ProfileRefusal.Reason.ACCOUNT_NUMBER_NOT_MASKED, "maskedNumber", "A bank account's number is held masked: send four or more X, x or * and then at most its last four digits, as XXXX1234");
        }
        record.setBankName(bankName);
        record.setIfsc(ifsc);
        record.setMaskedNumber(maskedNumber);
        record.setKind(kind);
        record.setNominatedForRefund(Boolean.TRUE.equals(nominatedForRefund));
        return record;
    }
}
