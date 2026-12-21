package com.thiru.wealthlens.portfolio.dto;

import java.util.List;

/**
 * What one registration of business-trust units did (W-600, D-1501): each stock code written, and each already on file with the
 * same kind, so a second run of the same list reports everything skipped and writes nothing.
 */
public record BusinessTrustRegistration(List<String> created, List<String> skipped) {

    public BusinessTrustRegistration {
        created = List.copyOf(created);
        skipped = List.copyOf(skipped);
    }
}
