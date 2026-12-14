package com.thiru.wealthlens.taxplanning.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stable id a stored draft gives each tenancy, house property and housing loan, and the third-party links that name
 * them by that id (W-504a, D-1379). A link by list position re-points silently once an entry before it is inserted or
 * removed (W-479); an id does not. A draft stored before W-504a holds no ids and names its links by position: it is read
 * with a deterministic id given to each entry and each position replaced by the id at it, and stored with ids at its next
 * save — the upgrade-on-read {@link FamilyLinks} makes for a family member (W-503).
 *
 * <p>{@code taxengine}'s {@code Tenancy}, {@code HouseProperty} and {@code HousingLoan} read none of this, so the ids are
 * stripped from a working copy before the draft binds ({@link DraftInputsMapper}).
 */
public final class DraftEntryIds {

    private DraftEntryIds() {
    }

    /** The id each tenancy, house property and housing loan of {@code document} carries, in entry order. */
    public static EntryIds idsOf(JsonNode document) {
        List<String> tenancyIds = new ArrayList<>();
        for (ObjectNode tenancy : entries(entered(document), "tenancies")) {
            tenancyIds.add(text(tenancy.get("id")));
        }
        List<EntryIds.House> houses = new ArrayList<>();
        for (ObjectNode house : entries(entered(document), "houseProperties")) {
            List<String> loanIds = new ArrayList<>();
            for (ObjectNode loan : entries(house, "loans")) {
                loanIds.add(text(loan.get("id")));
            }
            houses.add(new EntryIds.House(text(house.get("id")), loanIds));
        }
        return new EntryIds(tenancyIds, houses);
    }

    /**
     * {@code document} with an id given to every tenancy, house property and loan that has none, and every link stored
     * by position replaced by the id at that position (W-504a). A position past the end stays, so the next save refuses
     * it by its path.
     */
    static JsonNode named(JsonNode document) {
        JsonNode entered = entered(document);
        List<String> tenancyIds = nameEntries(entries(entered, "tenancies"), "tenancy-");
        List<EntryIds.House> houses = nameHouses(entries(entered, "houseProperties"));
        nameTenancyLinks(entries(thirdParties(document), "tenancyLandlords"), tenancyIds);
        nameLoanLinks(entries(thirdParties(document), "loanLenders"), houses);
        return document;
    }

    private static List<String> nameEntries(List<ObjectNode> entries, String prefix) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            ids.add(namedId(entries.get(i), prefix + i));
        }
        return ids;
    }

    private static List<EntryIds.House> nameHouses(List<ObjectNode> houses) {
        List<EntryIds.House> named = new ArrayList<>();
        for (int house = 0; house < houses.size(); house++) {
            List<String> loanIds = nameEntries(entries(houses.get(house), "loans"), "loan-" + house + "-");
            named.add(new EntryIds.House(namedId(houses.get(house), "house-" + house), loanIds));
        }
        return named;
    }

    private static void nameTenancyLinks(List<ObjectNode> links, List<String> tenancyIds) {
        for (ObjectNode link : links) {
            JsonNode position = link.get("tenancy");
            if (position != null && position.isIntegralNumber() && position.asInt() >= 0
                    && position.asInt() < tenancyIds.size()) {
                link.remove("tenancy");
                link.put("tenancyId", tenancyIds.get(position.asInt()));
            }
        }
    }

    private static void nameLoanLinks(List<ObjectNode> links, List<EntryIds.House> houses) {
        for (ObjectNode link : links) {
            JsonNode housePosition = link.get("house");
            JsonNode loanPosition = link.get("loan");
            if (housePosition == null || !housePosition.isIntegralNumber() || loanPosition == null
                    || !loanPosition.isIntegralNumber() || housePosition.asInt() < 0 || housePosition.asInt() >= houses.size()) {
                continue;
            }
            EntryIds.House house = houses.get(housePosition.asInt());
            if (loanPosition.asInt() >= 0 && loanPosition.asInt() < house.loanIds().size()) {
                link.remove("house");
                link.remove("loan");
                link.put("houseId", house.id());
                link.put("loanId", house.loanIds().get(loanPosition.asInt()));
            }
        }
    }

    /** Gives a fresh id to every tenancy, house property and loan that has none, so a patch's new entries are storable. */
    static void assign(JsonNode document) {
        JsonNode entered = entered(document);
        for (ObjectNode tenancy : entries(entered, "tenancies")) {
            give(tenancy);
        }
        for (ObjectNode house : entries(entered, "houseProperties")) {
            give(house);
            for (ObjectNode loan : entries(house, "loans")) {
                give(loan);
            }
        }
    }

    /**
     * Refuses a link stored by position, a blank or repeated entry id, or a link naming a tenancy, house property or loan
     * the draft does not hold (W-504a). A patch that removes an entry a link still names therefore fails here.
     *
     * @throws IllegalArgumentException naming the path
     */
    static void requireNamed(JsonNode document) {
        JsonNode entered = entered(document);
        List<String> tenancyIds = requireEntries(entries(entered, "tenancies"), "/entered/tenancies");
        List<ObjectNode> houseProperties = entries(entered, "houseProperties");
        List<String> houseIds = requireEntries(houseProperties, "/entered/houseProperties");
        Map<String, List<String>> loanIdsByHouse = new LinkedHashMap<>();
        for (int house = 0; house < houseProperties.size(); house++) {
            loanIdsByHouse.put(houseIds.get(house), requireEntries(entries(houseProperties.get(house), "loans"),
                    "/entered/houseProperties/" + house + "/loans"));
        }
        List<ObjectNode> tenancyLandlords = entries(thirdParties(document), "tenancyLandlords");
        for (int i = 0; i < tenancyLandlords.size(); i++) {
            String at = "/thirdParties/tenancyLandlords/" + i;
            requireNoPosition(tenancyLandlords.get(i), "tenancy", at + "/tenancy");
            requireHeld(at + "/tenancyId", text(tenancyLandlords.get(i).get("tenancyId")), tenancyIds, "/entered/tenancies");
        }
        List<ObjectNode> loanLenders = entries(thirdParties(document), "loanLenders");
        for (int i = 0; i < loanLenders.size(); i++) {
            String at = "/thirdParties/loanLenders/" + i;
            requireNoPosition(loanLenders.get(i), "house", at + "/house");
            requireNoPosition(loanLenders.get(i), "loan", at + "/loan");
            String houseId = text(loanLenders.get(i).get("houseId"));
            requireHeld(at + "/houseId", houseId, houseIds, "/entered/houseProperties");
            requireHeld(at + "/loanId", text(loanLenders.get(i).get("loanId")),
                    loanIdsByHouse.getOrDefault(houseId, List.of()), "/entered/houseProperties/" + houseId + "/loans");
        }
    }

    /** {@code document} with the ids stripped, as {@code taxengine}'s own entries bind it; the stored copy keeps them. */
    static JsonNode withoutIds(JsonNode document) {
        JsonNode copy = document.deepCopy();
        strip(entries(entered(copy), "tenancies"));
        for (ObjectNode house : entries(entered(copy), "houseProperties")) {
            house.remove("id");
            strip(entries(house, "loans"));
        }
        return copy;
    }

    private static String namedId(ObjectNode entry, String fallback) {
        if (!entry.hasNonNull("id")) {
            entry.put("id", fallback);
        }
        return text(entry.get("id"));
    }

    private static void give(ObjectNode entry) {
        if (!entry.hasNonNull("id")) {
            entry.put("id", UUID.randomUUID().toString());
        }
    }

    private static List<String> requireEntries(List<ObjectNode> entries, String at) {
        List<String> ids = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < entries.size(); i++) {
            String id = text(entries.get(i).get("id"));
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException(at + "/" + i + "/id must not be blank");
            }
            if (!seen.add(id)) {
                throw new IllegalArgumentException(at + "/" + i + "/id " + id + " is also the id of an earlier entry");
            }
            ids.add(id);
        }
        return ids;
    }

    private static void requireNoPosition(ObjectNode link, String field, String at) {
        if (link.get(field) != null) {
            throw new IllegalArgumentException(at + " names an entry by position; send the id the draft gave it");
        }
    }

    private static void requireHeld(String at, String id, List<String> held, String list) {
        if (id == null || !held.contains(id)) {
            throw new IllegalArgumentException(at + " " + id + " is not one of " + list);
        }
    }

    private static void strip(List<ObjectNode> entries) {
        entries.forEach(entry -> entry.remove("id"));
    }

    private static List<ObjectNode> entries(JsonNode parent, String list) {
        List<ObjectNode> found = new ArrayList<>();
        if (parent != null && parent.get(list) instanceof ArrayNode array) {
            for (JsonNode element : array) {
                if (element instanceof ObjectNode object) {
                    found.add(object);
                }
            }
        }
        return found;
    }

    private static JsonNode entered(JsonNode document) {
        return document.get("entered");
    }

    private static JsonNode thirdParties(JsonNode document) {
        return document.get("thirdParties");
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }

    /** The ids each tenancy, house property and housing loan of a draft carries, in entry order (W-504a). */
    public record EntryIds(List<String> tenancyIds, List<House> houses) {

        /** A caller with no stored document: ids {@code t0}… and, per house, {@code h<i>} with loans {@code l<i>-<j>}. */
        public static EntryIds of(int tenancies, int... loansByHouse) {
            List<String> tenancyIds = new ArrayList<>();
            for (int tenancy = 0; tenancy < tenancies; tenancy++) {
                tenancyIds.add("t" + tenancy);
            }
            List<House> houses = new ArrayList<>();
            for (int house = 0; house < loansByHouse.length; house++) {
                List<String> loanIds = new ArrayList<>();
                for (int loan = 0; loan < loansByHouse[house]; loan++) {
                    loanIds.add("l" + house + "-" + loan);
                }
                houses.add(new House("h" + house, loanIds));
            }
            return new EntryIds(tenancyIds, houses);
        }

        /** No entries: a document, or a caller, that names none. */
        public static final EntryIds NONE = new EntryIds(List.of(), List.of());

        public EntryIds {
            tenancyIds = List.copyOf(tenancyIds);
            houses = List.copyOf(houses);
        }

        /** The id of the tenancy at {@code at} in the entered facts, or null where the facts hold none there. */
        public String tenancyId(int at) {
            return at >= 0 && at < tenancyIds.size() ? tenancyIds.get(at) : null;
        }

        /** The id of the house property at {@code at} in the entered facts, or null where the facts hold none there. */
        public String houseId(int at) {
            return at >= 0 && at < houses.size() ? houses.get(at).id() : null;
        }

        /** The id of the loan at {@code loan} of the house property at {@code house}, or null where the facts hold none. */
        public String loanId(int house, int loan) {
            List<String> loanIds = house >= 0 && house < houses.size() ? houses.get(house).loanIds() : List.of();
            return loan >= 0 && loan < loanIds.size() ? loanIds.get(loan) : null;
        }

        /** A house property's id and its loans' ids, in entry order. */
        public record House(String id, List<String> loanIds) {

            public House {
                loanIds = List.copyOf(loanIds);
            }
        }
    }
}
