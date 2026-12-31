package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.tax.planning.workspace.DraftEntryRefusal.Reason;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The stable id a stored draft gives each employment, tenancy, house property and housing loan, and the links that name
 * them by that id (W-504a, W-504b; D-1379). A link by list position re-points silently once an entry before it is
 * inserted or removed (W-479); an id does not. A draft stored before W-504a holds no ids and names its links by position:
 * it is read with a deterministic id given to each entry and each position replaced by the id at it, and stored with ids
 * at its next save — the upgrade-on-read {@link FamilyLinks} makes for a family member (W-503).
 *
 * <p>{@code tax.engine}'s own records read none of this: the ids are stripped from a working copy before the draft binds,
 * and each employment id is turned back into the position {@code tax.engine} expects ({@link #forEngine}, W-504b). The name a
 * user gives a house property is kept and stripped the same way (W-803).
 */
public final class DraftEntryIds {

    /** The entered kinds that name the employment they come from, by id (W-504b); a guard holds it to {@code EnteredFacts}. */
    static final List<String> EMPLOYMENT_LINKED_KINDS = List.of("retirementPayments", "accommodations", "medicalTreatmentAbroad",
            "vehicles", "meals", "gifts", "loans", "expenseBenefits", "assetsLent", "assetsTransferred", "householdBenefits",
            "childEducation", "shareAllotments", "employerContributions", "recognisedFundInterest");

    private static final int LONGEST_NAME = 100;

    private DraftEntryIds() {
    }

    /** The id each employment, tenancy, house property and housing loan of {@code document} carries, in entry order. */
    public static EntryIds idsOf(JsonNode document) {
        JsonNode entered = entered(document);
        List<String> employmentIds = ids(entries(entered, "employments"));
        List<String> tenancyIds = ids(entries(entered, "tenancies"));
        List<EntryIds.House> houses = new ArrayList<>();
        for (ObjectNode house : entries(entered, "houseProperties")) {
            houses.add(new EntryIds.House(text(house.get("id")), nameOf(house), ids(entries(house, "loans"))));
        }
        return new EntryIds(employmentIds, tenancyIds, houses);
    }

    private static List<String> ids(List<ObjectNode> entries) {
        return entries.stream().map(entry -> text(entry.get("id"))).toList();
    }

    /**
     * {@code document} with an id given to every employment, tenancy, house property and loan that has none, and every
     * link stored by position replaced by the id at that position (W-504a, W-504b). A position past the end stays, so the
     * next save refuses it by its path.
     */
    static JsonNode named(JsonNode document) {
        JsonNode entered = entered(document);
        List<String> employmentIds = nameEntries(entries(entered, "employments"), "employment-");
        nameEmploymentLinks(document, employmentIds);
        List<String> tenancyIds = nameEntries(entries(entered, "tenancies"), "tenancy-");
        List<EntryIds.House> houses = nameHouses(entries(entered, "houseProperties"));
        nameTenancyLinks(entries(thirdParties(document), "tenancyLandlords"), tenancyIds);
        nameLoanLinks(entries(thirdParties(document), "loanLenders"), houses);
        return document;
    }

    /**
     * {@code document}, written again from the engine's facts, which hold no ids: its entries carry {@code ids} once more, in order, so a
     * patch can name an entry as the draft does (W-966).
     */
    static JsonNode named(JsonNode document, EntryIds ids) {
        JsonNode entered = entered(document);
        giveBack(entries(entered, "employments"), ids.employmentIds());
        giveBack(entries(entered, "tenancies"), ids.tenancyIds());
        List<ObjectNode> houses = entries(entered, "houseProperties");
        giveBack(houses, ids.houses().stream().map(EntryIds.House::id).toList());
        for (int house = 0; house < Math.min(houses.size(), ids.houses().size()); house++) {
            giveBack(entries(houses.get(house), "loans"), ids.houses().get(house).loanIds());
        }
        return named(document);
    }

    private static void giveBack(List<ObjectNode> entries, List<String> ids) {
        for (int i = 0; i < Math.min(entries.size(), ids.size()); i++) {
            entries.get(i).put("id", ids.get(i));
        }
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
            named.add(new EntryIds.House(namedId(houses.get(house), "house-" + house), nameOf(houses.get(house)), loanIds));
        }
        return named;
    }

    private static void nameEmploymentLinks(JsonNode document, List<String> employmentIds) {
        for (ObjectNode year : entries(document, "employerYears")) {
            nameEmployment(year, employmentIds);
        }
        for (String kind : EMPLOYMENT_LINKED_KINDS) {
            for (ObjectNode entry : entries(entered(document), kind)) {
                nameEmployment(entry, employmentIds);
            }
        }
    }

    private static void nameEmployment(ObjectNode entry, List<String> employmentIds) {
        JsonNode position = entry.get("employment");
        if (position != null && position.isIntegralNumber() && position.asInt() >= 0
                && position.asInt() < employmentIds.size()) {
            entry.remove("employment");
            entry.put("employmentId", employmentIds.get(position.asInt()));
        }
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

    /**
     * The entered lists a document names by position rather than by id (W-578), as paths under the document: its employments,
     * tenancies or house properties (with their loans).
     */
    static Set<String> positionLinkedLists(JsonNode document) {
        Set<String> lists = new LinkedHashSet<>();
        if (employmentByPosition(document)) {
            lists.add("/entered/employments");
        }
        if (entries(thirdParties(document), "tenancyLandlords").stream()
                .anyMatch(link -> isPosition(link.get("tenancy")))) {
            lists.add("/entered/tenancies");
        }
        if (entries(thirdParties(document), "loanLenders").stream()
                .anyMatch(link -> isPosition(link.get("house")) || isPosition(link.get("loan")))) {
            lists.add("/entered/houseProperties");
        }
        return lists;
    }

    private static boolean employmentByPosition(JsonNode document) {
        if (entries(document, "employerYears").stream().anyMatch(year -> isPosition(year.get("employment")))) {
            return true;
        }
        for (String kind : EMPLOYMENT_LINKED_KINDS) {
            if (entries(entered(document), kind).stream().anyMatch(entry -> isPosition(entry.get("employment")))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPosition(JsonNode node) {
        return node != null && node.isIntegralNumber() && node.asInt() >= 0;
    }

    /** Gives a fresh id to every employment, tenancy, house property and loan that has none, so a patch's new entries store. */
    static void assign(JsonNode document) {
        JsonNode entered = entered(document);
        for (ObjectNode employment : entries(entered, "employments")) {
            give(employment);
        }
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
     * Refuses a link stored by position, a blank or repeated entry id, or a link naming an employment, tenancy, house
     * property or loan the draft does not hold (W-504a, W-504b), and a house property's name that is no short text (W-803). A patch that removes an entry a link still names
     * therefore fails here.
     *
     * @throws IllegalArgumentException naming the path
     */
    static void requireNamed(JsonNode document) {
        JsonNode entered = entered(document);
        List<String> employmentIds = requireEntries(entries(entered, "employments"), "/entered/employments");
        requireEmploymentLinks(document, employmentIds);
        List<String> tenancyIds = requireEntries(entries(entered, "tenancies"), "/entered/tenancies");
        List<ObjectNode> houseProperties = entries(entered, "houseProperties");
        List<String> houseIds = requireEntries(houseProperties, "/entered/houseProperties");
        Map<String, List<String>> loanIdsByHouse = new LinkedHashMap<>();
        for (int house = 0; house < houseProperties.size(); house++) {
            requireName(houseProperties.get(house), "/entered/houseProperties/" + house + "/name");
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

    private static void requireEmploymentLinks(JsonNode document, List<String> employmentIds) {
        List<ObjectNode> years = entries(document, "employerYears");
        for (int i = 0; i < years.size(); i++) {
            requireEmployment(years.get(i), "/employerYears/" + i, employmentIds);
        }
        for (String kind : EMPLOYMENT_LINKED_KINDS) {
            List<ObjectNode> linked = entries(entered(document), kind);
            for (int i = 0; i < linked.size(); i++) {
                requireEmployment(linked.get(i), "/entered/" + kind + "/" + i, employmentIds);
            }
        }
    }

    private static void requireEmployment(ObjectNode entry, String at, List<String> employmentIds) {
        requireNoPosition(entry, "employment", at + "/employment");
        requireHeld(at + "/employmentId", text(entry.get("employmentId")), employmentIds, "/entered/employments");
    }

    /** {@code document} with the ids and the houses' names stripped, as {@code tax.engine}'s own entries bind it; the stored copy keeps them. */
    static JsonNode withoutIds(JsonNode document) {
        JsonNode copy = document.deepCopy();
        strip(entries(entered(copy), "employments"));
        strip(entries(entered(copy), "tenancies"));
        for (ObjectNode house : entries(entered(copy), "houseProperties")) {
            house.remove("id");
            house.remove("name");
            strip(entries(house, "loans"));
        }
        return copy;
    }

    /**
     * {@code document} as {@code tax.engine} binds it (W-504b): every entry id stripped, and each {@code employmentId}
     * replaced by the position of that employment in {@code /entered/employments}, which the engine's records name.
     */
    static JsonNode forEngine(JsonNode document) {
        JsonNode copy = withoutIds(document);
        Map<String, Integer> indexOf = new LinkedHashMap<>();
        List<ObjectNode> employments = entries(entered(document), "employments");
        for (int i = 0; i < employments.size(); i++) {
            indexOf.put(text(employments.get(i).get("id")), i);
        }
        JsonNode entered = entered(copy);
        for (String kind : EMPLOYMENT_LINKED_KINDS) {
            for (ObjectNode entry : entries(entered, kind)) {
                JsonNode id = entry.get("employmentId");
                if (id != null && indexOf.containsKey(id.asString())) {
                    entry.remove("employmentId");
                    entry.put("employment", indexOf.get(id.asString()));
                }
            }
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
                throw DraftEntryRefusal.of(Reason.VALUE_MISSING, at + "/" + i + "/id", at + "/" + i + "/id must not be blank");
            }
            if (!seen.add(id)) {
                throw DraftEntryRefusal.of(Reason.ID_REPEATED, at + "/" + i + "/id", at + "/" + i + "/id " + id + " is also the id of an earlier entry");
            }
            ids.add(id);
        }
        return ids;
    }

    private static void requireName(ObjectNode house, String at) {
        JsonNode name = house.get("name");
        if (name == null || name.isNull()) {
            return;
        }
        if (!name.isString() || name.asString().isBlank() || name.asString().length() > LONGEST_NAME) {
            throw DraftEntryRefusal.of(Reason.NAME_NOT_SHORT_TEXT, at, at + " must be text of 1 to " + LONGEST_NAME + " characters, or absent");
        }
    }

    private static Optional<String> nameOf(ObjectNode house) {
        return Optional.ofNullable(text(house.get("name")));
    }

    private static void requireNoPosition(ObjectNode link, String field, String at) {
        if (link.get(field) != null) {
            throw DraftEntryRefusal.of(Reason.NAMED_BY_PLACE, at, at + " names an entry by position; send the id the draft gave it");
        }
    }

    private static void requireHeld(String at, String id, List<String> held, String list) {
        if (id == null || !held.contains(id)) {
            throw DraftEntryRefusal.of(id == null ? Reason.VALUE_MISSING : Reason.NOT_ENTERED, at, at + " " + id + " is not one of " + list);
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

    /** The ids each employment, tenancy, house property and housing loan of a draft carries, in entry order. */
    public record EntryIds(List<String> employmentIds, List<String> tenancyIds, List<House> houses) {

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
                houses.add(new House("h" + house, Optional.empty(), loanIds));
            }
            return new EntryIds(List.of(), tenancyIds, houses);
        }

        /** A caller with no stored document: employment ids {@code employment-0}…, as {@link DraftEntryIds#named} gives. */
        public static EntryIds ofEmployments(int employments) {
            List<String> employmentIds = new ArrayList<>();
            for (int employment = 0; employment < employments; employment++) {
                employmentIds.add("employment-" + employment);
            }
            return new EntryIds(employmentIds, List.of(), List.of());
        }

        /** No entries: a document, or a caller, that names none. */
        public static final EntryIds NONE = new EntryIds(List.of(), List.of(), List.of());

        public EntryIds {
            employmentIds = List.copyOf(employmentIds);
            tenancyIds = List.copyOf(tenancyIds);
            houses = List.copyOf(houses);
        }

        /** The id of the employment at {@code at} in the entered facts, or null where the facts hold none there. */
        public String employmentId(int at) {
            return at >= 0 && at < employmentIds.size() ? employmentIds.get(at) : null;
        }

        /** The position of the employment with this id in the entered facts, or -1 where the draft holds none. */
        public int employmentIndex(String employmentId) {
            return employmentIds.indexOf(employmentId);
        }

        /** The id of the tenancy at {@code at} in the entered facts, or null where the facts hold none there. */
        public String tenancyId(int at) {
            return at >= 0 && at < tenancyIds.size() ? tenancyIds.get(at) : null;
        }

        /** The id of the house property at {@code at} in the entered facts, or null where the facts hold none there. */
        public String houseId(int at) {
            return at >= 0 && at < houses.size() ? houses.get(at).id() : null;
        }

        /** The name the user gave the house property at {@code at} in the entered facts; empty where they gave none. */
        public Optional<String> houseName(int at) {
            return at >= 0 && at < houses.size() ? houses.get(at).name() : Optional.empty();
        }

        /** The id of the loan at {@code loan} of the house property at {@code house}, or null where the facts hold none. */
        public String loanId(int house, int loan) {
            List<String> loanIds = house >= 0 && house < houses.size() ? houses.get(house).loanIds() : List.of();
            return loan >= 0 && loan < loanIds.size() ? loanIds.get(loan) : null;
        }

        /** A house property's id, the name the user gave it if any, and its loans' ids, in entry order. */
        public record House(String id, Optional<String> name, List<String> loanIds) {

            public House {
                loanIds = List.copyOf(loanIds);
            }
        }
    }
}
