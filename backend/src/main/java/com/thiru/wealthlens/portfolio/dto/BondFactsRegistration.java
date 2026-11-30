package com.thiru.wealthlens.portfolio.dto;

import java.util.List;

/**
 * What one registration of bonds' facts did (W-437c): each bond written, and each already on file with the same facts, so a second
 * run of the same list reports everything skipped and writes nothing.
 */
public record BondFactsRegistration(List<String> created, List<String> skipped) {

    public BondFactsRegistration {
        created = List.copyOf(created);
        skipped = List.copyOf(skipped);
    }
}
