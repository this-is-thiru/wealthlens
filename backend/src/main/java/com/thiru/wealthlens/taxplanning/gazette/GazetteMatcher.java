package com.thiru.wealthlens.taxplanning.gazette;

import com.thiru.wealthlens.taxengine.api.ProvisionCitation;
import com.thiru.wealthlens.taxplanning.isolation.ChildReply;
import com.thiru.wealthlens.taxplanning.isolation.IsolatedChild;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides whether a Gazette copy may change a shipped pack (W-236 E1a, E3). The copy is read by {@link GazetteReadChild} in a child
 * process under the watch's limits (W-398f), which names the lead's page, terms and sections; here each section is mapped to the
 * shipped rules citing it — for the owner's triage, never a finding that the rule changed.
 */
public final class GazetteMatcher {

    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .build();

    private final String terms;

    private final Map<String, Set<String>> rulesBySection;

    private final IsolatedChild reader;

    private final Duration readBudget;

    /**
     * @param settings the terms, the child's limits and its wall clock
     * @param cited what the shipped packs cite, from {@code TaxCalculator.provisionsCited}
     */
    public GazetteMatcher(GazetteWatchSettings settings, List<ProvisionCitation> cited) {
        this(settings, cited, IsolatedChild.of(GazetteReadChild.class, settings.limits()));
    }

    GazetteMatcher(GazetteWatchSettings settings, List<ProvisionCitation> cited, IsolatedChild reader) {
        this.terms = STRICT.writeValueAsString(new GazetteReading.Terms(settings.leadWhenAny(), settings.leadWhenAll()));
        this.rulesBySection = cited.stream().collect(Collectors.groupingBy(
                citation -> citation.act() + " s." + citation.section(),
                Collectors.mapping(ProvisionCitation::ruleId, Collectors.toCollection(TreeSet::new))));
        this.reader = reader;
        this.readBudget = settings.readBudget();
    }

    /**
     * Whether the copy is a lead, and why; empty where it names none of the terms.
     *
     * @throws UncheckedIOException where the copy is not a readable PDF or the child could not read it within its limits
     */
    public Optional<GazetteMatch> match(byte[] pdf) {
        GazetteReading reading = switch (reader.run(terms, pdf, readBudget)) {
            case ChildReply.Answered answered -> understood(answered.bytes());
            case ChildReply.Failed failed -> throw unreadable("The copy could not be read in isolation: " + failed.reason());
        };
        if (reading.outcome() == GazetteReading.Outcome.UNREADABLE) {
            throw unreadable("The copy is not a readable PDF: " + reading.reason());
        }
        if (reading.page() == 0) {
            return Optional.empty();
        }
        return Optional.of(new GazetteMatch(reading.page(), reading.matchedTerms(), affected(reading.sectionsCited())));
    }

    private List<String> affected(List<String> sections) {
        Set<String> affected = new TreeSet<>();
        sections.forEach(section -> rulesBySection.getOrDefault(section, Set.of()).forEach(rule -> affected.add(section + " " + rule)));
        return new ArrayList<>(affected);
    }

    private static GazetteReading understood(byte[] reply) {
        try {
            return STRICT.readValue(reply, GazetteReading.class);
        } catch (JacksonException e) {
            throw unreadable("The copy could not be read in isolation: the reader's reply was not understood");
        }
    }

    private static UncheckedIOException unreadable(String why) {
        return new UncheckedIOException(why, new IOException(why));
    }
}
