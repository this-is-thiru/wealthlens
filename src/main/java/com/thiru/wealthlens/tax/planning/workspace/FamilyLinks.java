package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryRefusal.Reason;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The places a draft names a member of the profile's family, by the member's id (W-503, D-1282): a health payment's people, a
 * disabled dependant, a specified-disease treatment and a leave-travel traveller. A position in the family list would re-point
 * every one of them once a member left the list. A draft stored before W-503 named them by position, in the order the members
 * were added (W-501); it is read with each position replaced by the id of the member at it, and stored so at its next save.
 */
final class FamilyLinks {

    private FamilyLinks() {
    }

    /** One link: where it is, what it holds, and how to make it name {@code id}. */
    private record Link(String path, JsonNode value, Consumer<String> rename) {
    }

    /**
     * {@code document} with each position stored before W-503 replaced by the id of the member at it in {@code family}, the ids
     * in the order the members were added; a position no member holds stays, so the next save refuses it by its path.
     */
    static JsonNode named(JsonNode document, List<String> family) {
        for (Link link : links(document)) {
            if (link.value().isIntegralNumber() && link.value().asInt() >= 0 && link.value().asInt() < family.size()) {
                link.rename().accept(family.get(link.value().asInt()));
            }
        }
        return document;
    }

    /**
     * @throws BadRequestException naming the path, when a link is a position rather than an id, or names an id {@code family} does
     *     not hold
     */
    static void requireNamed(JsonNode document, Set<String> family, String profileId) {
        for (Link link : links(document)) {
            if (link.value().isNumber()) {
                throw DraftEntryRefusal.of(Reason.NAMED_BY_PLACE, link.path(), link.path() + " names a family member by position; send the member's id from GET"
                        + " /api/v1/me/tax/profiles/" + profileId + "/family-members");
            }
            if (link.value().isString() && !family.contains(link.value().asString())) {
                throw DraftEntryRefusal.of(Reason.NOT_IN_PROFILE, link.path(), link.path() + " names family member " + link.value().asString()
                        + ", which is not in the profile's family");
            }
        }
    }

    /** Whether {@code document} names family member {@code id}. */
    static boolean name(JsonNode document, String id) {
        return links(document).stream().anyMatch(link -> link.value().isString() && link.value().asString().equals(id));
    }

    /**
     * Whether a stored document, or the patch an older revision kept instead of one, names any member by position: such a link
     * names somebody else once a member leaves the list (W-748).
     */
    static boolean anyByPosition(JsonNode stored) {
        if (stored.isObject()) {
            boolean patchesALink = stored.path("path").asString("").contains("/familyMember") && holdsNumber(stored.path("value"));
            return patchesALink || stored.properties().stream().anyMatch(field ->
                    field.getKey().startsWith("familyMember") && holdsNumber(field.getValue()) || anyByPosition(field.getValue()));
        }
        return stored.isArray() && stored.valueStream().anyMatch(FamilyLinks::anyByPosition);
    }

    private static boolean holdsNumber(JsonNode value) {
        return value.isNumber() || value.isArray() && value.valueStream().anyMatch(JsonNode::isNumber);
    }

    private static List<Link> links(JsonNode document) {
        List<Link> links = new ArrayList<>();
        JsonNode entered = document.get("entered");
        each(entered, "/entered", "healthPayments", (payment, at) -> {
            if (payment.get("familyMembers") instanceof ArrayNode members) {
                for (int i = 0; i < members.size(); i++) {
                    int index = i;
                    links.add(new Link(at + "/familyMembers/" + i, members.get(i), id -> {
                        JsonNode current = payment.get("familyMembers");
                        ArrayNode renamed = JsonNodeFactory.instance.arrayNode();
                        for (int j = 0; j < current.size(); j++) {
                            if (j == index) {
                                renamed.add(id);
                            } else {
                                renamed.add(current.get(j));
                            }
                        }
                        payment.set("familyMembers", renamed);
                    }));
                }
            }
        });
        each(entered, "/entered", "disabledDependantSupport", (support, at) -> member(links, support, at));
        each(entered, "/entered", "specifiedDiseaseTreatment", (treatment, at) -> member(links, treatment, at));
        each(entered, "/entered", "leaveTravel",
                (journey, at) -> each(journey, at, "travellers", (traveller, travellerAt) -> member(links, traveller, travellerAt)));
        return links;
    }

    private static void member(List<Link> links, ObjectNode holder, String at) {
        JsonNode value = holder.get("familyMember");
        if (value != null && !value.isNull()) {
            links.add(new Link(at + "/familyMember", value, id -> holder.put("familyMember", id)));
        }
    }

    private interface Entry {
        void accept(ObjectNode entry, String path);
    }

    private static void each(JsonNode parent, String parentPath, String list, Entry entry) {
        if (parent != null && parent.get(list) instanceof ArrayNode entries) {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i) instanceof ObjectNode object) {
                    entry.accept(object, parentPath + "/" + list + "/" + i);
                }
            }
        }
    }
}
