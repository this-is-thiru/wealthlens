package com.thiru.wealthlens.portfolio.dto;

import java.util.List;

/**
 * What one registration of maturities did (W-540q12): each stock code written, and each already on file with the same day, so a
 * second run of the same list reports everything skipped and writes nothing.
 */
public record MaturityRegistration(List<String> created, List<String> skipped) {

    public MaturityRegistration {
        created = List.copyOf(created);
        skipped = List.copyOf(skipped);
    }
}
