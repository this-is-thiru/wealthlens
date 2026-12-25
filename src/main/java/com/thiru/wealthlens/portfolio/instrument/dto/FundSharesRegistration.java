package com.thiru.wealthlens.portfolio.instrument.dto;

import java.util.List;

/**
 * What one registration of funds' shares did (W-437a): each fund and year written, and each already on file with the same
 * shares, so a second run of the same list reports everything skipped and writes nothing.
 */
public record FundSharesRegistration(List<String> created, List<String> skipped) {

    public FundSharesRegistration {
        created = List.copyOf(created);
        skipped = List.copyOf(skipped);
    }
}
