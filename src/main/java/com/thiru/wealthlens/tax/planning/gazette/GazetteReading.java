package com.thiru.wealthlens.tax.planning.gazette;

import java.util.List;

/**
 * What {@link GazetteReadChild} found in one copy (W-398f): the first page by which the copy named a lead's terms, the terms,
 * and the sections of the Income-tax Act, 1961 / 2025 that page and the next two name. The child knows no rule; the
 * application maps each section to the shipped rules citing it.
 *
 * @param page the lead's page, or 0 where the copy is no lead or was not read
 * @param sectionsCited each as {@code "<act> s.<section>"}, for example {@code "1961 s.10"}
 * @param reason why the copy was not read; empty when it was
 */
public record GazetteReading(Outcome outcome, int page, List<String> matchedTerms, List<String> sectionsCited, String reason) {

    public GazetteReading {
        matchedTerms = List.copyOf(matchedTerms);
        sectionsCited = List.copyOf(sectionsCited);
    }

    /** Whether the copy could be read at all. */
    public enum Outcome {
        READ,
        UNREADABLE
    }

    /** The terms a copy is searched for, handed to the child as its one argument. */
    public record Terms(List<String> leadWhenAny, List<String> leadWhenAll) {

        public Terms {
            leadWhenAny = List.copyOf(leadWhenAny);
            leadWhenAll = List.copyOf(leadWhenAll);
        }
    }
}
