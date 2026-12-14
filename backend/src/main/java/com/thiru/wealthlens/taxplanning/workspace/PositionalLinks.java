package com.thiru.wealthlens.taxplanning.workspace;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The links in a draft that name an entry by its position in a list, and what a patch does to them (W-479). A patch is carried
 * out one operation at a time: removing an entry re-points every link naming a later one down by one, and inserting one before
 * the end re-points every link at or after it up by one, so each link keeps naming the entry it named; removing an entry a link
 * still names is refused. A list replaced whole is the client's statement of every position, and moves nothing.
 *
 * <p>Only the employment links are still positional (W-504b retires them); a tenancy, house property or loan is named by the id
 * the draft gave it, so removing or inserting one moves nothing ({@link DraftEntryIds}, W-504a).
 */
final class PositionalLinks {

    /** The entered kinds that name the employment they come from, by position; {@code PositionalLinksTest} holds it to {@code EnteredFacts}. */
    static final List<String> EMPLOYMENT_LINKED_KINDS = List.of("retirementPayments", "accommodations", "medicalTreatmentAbroad",
            "vehicles", "meals", "gifts", "loans", "expenseBenefits", "assetsLent", "assetsTransferred", "householdBenefits",
            "childEducation", "shareAllotments", "employerContributions", "recognisedFundInterest");

    private static final Map<String, Linked> LISTS = Map.of(
            "/entered/employments/", new Linked("employment", employmentLinks()));

    private PositionalLinks() {
    }

    /**
     * The document after the patch, and the patch as carried out — each operation sent, then a {@code replace} for each link it
     * moved — so a revision replayed as stored arrives where the save did.
     */
    record Carried(JsonNode document, ArrayNode patch) {
    }

    /** @throws IllegalArgumentException naming the link, when an operation removes an entry a link names */
    static Carried carry(JsonNode document, JsonNode operations) {
        if (!operations.isArray()) {
            throw new BadRequestException("A patch is an array of operations");
        }
        JsonNode current = document;
        ArrayNode carried = JsonNodeFactory.instance.arrayNode();
        for (JsonNode operation : operations) {
            Optional<Shift> shift = shiftOf(current, operation);
            JsonNode before = current;
            shift.ifPresent(moved -> moved.requireUnnamed(before));
            current = JsonPatchApplier.apply(current, JsonNodeFactory.instance.arrayNode().add(operation));
            carried.add(operation);
            JsonNode after = current;
            shift.ifPresent(moved -> moved.repoint(after, carried));
        }
        return new Carried(current, carried);
    }

    private static Optional<Shift> shiftOf(JsonNode document, JsonNode operation) {
        String op = operation.path("op").asString("");
        String path = operation.path("path").asString("");
        Optional<Target> target = targetOf(path);
        if (!"add".equals(op) && !"remove".equals(op) || target.isEmpty() || !target.get().position().matches("0|[1-9][0-9]{0,8}")) {
            return Optional.empty();
        }
        int position = Integer.parseInt(target.get().position());
        if ("remove".equals(op)) {
            return Optional.of(new Shift(target.get().linked(), position, -1));
        }
        boolean beforeTheEnd = position < document.at(target.get().list()).size();
        return beforeTheEnd ? Optional.of(new Shift(target.get().linked(), position, 1)) : Optional.empty();
    }

    private static Optional<Target> targetOf(String path) {
        return LISTS.entrySet().stream()
                .filter(list -> path.startsWith(list.getKey()) && path.indexOf('/', list.getKey().length()) < 0)
                .findFirst()
                .map(list -> new Target(list.getKey().substring(0, list.getKey().length() - 1),
                        path.substring(list.getKey().length()), list.getValue()));
    }

    private static List<Link> employmentLinks() {
        List<Link> links = new ArrayList<>();
        links.add(new Link("/employerYears", "employment"));
        EMPLOYMENT_LINKED_KINDS.forEach(kind -> links.add(new Link("/entered/" + kind, "employment")));
        return List.copyOf(links);
    }

    /** A list whose entries links name, what one of its entries is called, and the links that name them. */
    private record Linked(String entry, List<Link> links) {
    }

    /** An operation's list, its position token, and the links into that list. */
    private record Target(String list, String position, Linked linked) {
    }

    /** The elements of {@code array} whose {@code field} names an entry by position. */
    private record Link(String array, String field) {

        void forEachNaming(JsonNode document, LinkVisitor visitor) {
            JsonNode elements = document.at(array);
            for (int i = 0; i < elements.size(); i++) {
                JsonNode element = elements.get(i);
                JsonNode named = element.get(field);
                if (named != null && named.isIntegralNumber()) {
                    visitor.visit((ObjectNode) element, array + "/" + i + "/" + field, named.asInt());
                }
            }
        }
    }

    @FunctionalInterface
    private interface LinkVisitor {
        void visit(ObjectNode element, String path, int position);
    }

    /** An entry removed ({@code by} -1) or inserted ({@code by} 1) at {@code position} of a linked list. */
    private record Shift(Linked linked, int position, int by) {

        void requireUnnamed(JsonNode document) {
            if (by > 0) {
                return;
            }
            linked.links().forEach(link -> link.forEachNaming(document, (element, path, named) -> {
                if (named == position) {
                    throw new IllegalArgumentException(path + " names " + linked.entry() + " " + named + ", which this patch removes;"
                            + " remove or re-point the link first, in the same patch");
                }
            }));
        }

        void repoint(JsonNode document, ArrayNode carried) {
            linked.links().forEach(link -> link.forEachNaming(document, (element, path, named) -> {
                if (by < 0 ? named > position : named >= position) {
                    element.put(link.field(), named + by);
                    carried.addObject().put("op", "replace").put("path", path).put("value", named + by);
                }
            }));
        }
    }
}
