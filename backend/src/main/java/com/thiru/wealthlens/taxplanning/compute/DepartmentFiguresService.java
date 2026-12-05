package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.taxengine.api.CertificateLayout;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.rules.id.CertificateCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxplanning.documents.DocumentSwitch;
import com.thiru.wealthlens.taxplanning.documents.ingest.DocumentConfirmation;
import com.thiru.wealthlens.taxplanning.documents.ingest.DocumentType;
import com.thiru.wealthlens.taxplanning.documents.ingest.ExtractedValue;
import com.thiru.wealthlens.taxplanning.documents.store.DocumentSettings;
import com.thiru.wealthlens.taxplanning.documents.store.StoredConfirmation;
import com.thiru.wealthlens.taxplanning.documents.store.StoredConfirmationRepository;
import com.thiru.wealthlens.taxplanning.documents.store.StoredDocument;
import com.thiru.wealthlens.taxplanning.documents.store.StoredDocumentRepository;
import com.thiru.wealthlens.taxplanning.documents.store.StoredParseAttempt;
import com.thiru.wealthlens.taxplanning.documents.store.StoredParseAttemptRepository;
import com.thiru.wealthlens.taxplanning.protection.ReadSubject;
import com.thiru.wealthlens.taxplanning.protection.TaxAccessLog;
import com.thiru.wealthlens.taxplanning.workspace.DraftService;
import com.thiru.wealthlens.taxplanning.workspace.FilingDraft;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the department's confirmed figures for a draft's profile and tax year at request time, without copying anything into
 * the draft ({@code DR 05} M4.2; W-455c1 C2a, C3a). Behind the documents switch; reading a confirmed statement is recorded in
 * the access log.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DepartmentFiguresService {

    /** Printed word for an active detail row in Form No. 168 (sources/2026-12-04-ais-import.md row 17). */
    private static final String ACTIVE_STATUS = "Active";

    /** Rule 245(1)'s ninety-day upload window, stated in words without a computed date (W-455c C3a). */
    static final String PARTIAL_NOTE = "This statement was uploaded on or before the tax year ended. Under Income-tax Rules, "
            + "2026 rule 245(1), the department has ninety days from the end of the month in which it receives information to "
            + "upload it, so a later statement can still grow.";

    private static final Pattern ITEM_FIELD = Pattern.compile("^(partB[^.]*)\\.item(\\d+)\\.row(\\d+)\\.(.+)$");
    private static final Pattern ITEM_CATEGORY = Pattern.compile("^(partB[^.]*)\\.item(\\d+)\\.category$");
    private static final Pattern DETAIL_STATUS = Pattern.compile("^(partB[^.]*)\\.item(\\d+)\\.detail\\.row(\\d+)\\.status$");

    private final DocumentSettings settings;
    private final DraftService draftService;
    private final StoredDocumentRepository documents;
    private final StoredParseAttemptRepository attempts;
    private final StoredConfirmationRepository confirmations;
    private final TaxLaw taxLaw;
    private final TaxAccessLog accessLog;

    /**
     * The year's latest confirmed AIS items beside the draft. No confirmed AIS yields an empty item list and absent statement.
     */
    public DepartmentFigures figures(String email, String draftId) {
        DocumentSwitch.requireEnabled(settings);
        FilingDraft draft = draftService.ownedDraft(email, draftId).draft();
        return readConfirmedAis(email, draft, TaxYearId.of(draft.getTaxYearStart()));
    }

    /**
     * Confirmed AIS items for the draft's year when the documents switch is on; empty when the switch is off or no AIS is
     * confirmed (W-324 C4a).
     */
    List<DepartmentFigures.Item> confirmedAisItemsIfEnabled(String email, FilingDraft draft) {
        if (!settings.enabled()) {
            return List.of();
        }
        return readConfirmedAis(email, draft, TaxYearId.of(draft.getTaxYearStart())).items();
    }

    private DepartmentFigures readConfirmedAis(String email, FilingDraft draft, TaxYearId year) {
        List<StoredDocument> statements = documents.findByProfileId(draft.getProfileId()).stream()
                .filter(document -> document.getTaxYearStart() == draft.getTaxYearStart())
                .filter(document -> document.getDocumentType() == DocumentType.FORM_168)
                .sorted(Comparator.comparing(StoredDocument::getUploadedAt).thenComparing(StoredDocument::getId)).toList();
        if (statements.isEmpty()) {
            return empty(draft.getId(), draft, year);
        }
        Map<String, DocumentConfirmation> confirmed = confirmedReadings(statements);
        Optional<StoredDocument> latest = statements.stream().filter(document -> confirmed.containsKey(document.getId()))
                .reduce((first, second) -> second);
        if (latest.isEmpty()) {
            return empty(draft.getId(), draft, year);
        }
        StoredDocument document = latest.get();
        accessLog.record(email, ReadSubject.DOCUMENT, document.getId());
        LocalDate uploadedOn = document.getUploadedAt().toLocalDate();
        boolean beforeYearEnded = !uploadedOn.isAfter(year.endsOn());
        DepartmentFigures.Statement statement = new DepartmentFigures.Statement(document.getId(), uploadedOn, beforeYearEnded,
                beforeYearEnded ? Optional.of(PARTIAL_NOTE) : Optional.empty());
        List<DepartmentFigures.Item> items = itemsFrom(confirmed.get(document.getId()).acceptedFields(), partOrder(year));
        return new DepartmentFigures(draft.getId(), draft.getCurrentRevision(), year.label(), Optional.of(statement), items);
    }

    private static DepartmentFigures empty(String draftId, FilingDraft draft, TaxYearId year) {
        return new DepartmentFigures(draftId, draft.getCurrentRevision(), year.label(), Optional.empty(), List.of());
    }

    private List<String> partOrder(TaxYearId year) {
        return taxLaw.certificate(year, new CertificateCode(DocumentType.FORM_168.name()))
                .map(layout -> layout.parts().stream().map(CertificateLayout.PartHeading::path).toList())
                .orElse(List.of());
    }

    /** Each document's latest reading the person confirmed: a later unconfirmed reading does not displace it. */
    private Map<String, DocumentConfirmation> confirmedReadings(List<StoredDocument> statements) {
        List<StoredParseAttempt> read = attempts.findByDocumentIdIn(statements.stream().map(StoredDocument::getId).toList());
        if (read.isEmpty()) {
            return Map.of();
        }
        Map<String, StoredConfirmation> byAttempt = confirmations.findAllById(read.stream().map(StoredParseAttempt::getId).toList())
                .stream().collect(Collectors.toMap(StoredConfirmation::getId, Function.identity()));
        return read.stream().filter(attempt -> byAttempt.containsKey(attempt.getId()))
                .collect(Collectors.toMap(StoredParseAttempt::getDocumentId, Function.identity(),
                        BinaryOperator.maxBy(Comparator.comparing(StoredParseAttempt::getStartedAt)
                                .thenComparing(StoredParseAttempt::getId))))
                .values().stream().collect(Collectors.toMap(StoredParseAttempt::getDocumentId,
                        attempt -> byAttempt.get(attempt.getId()).toRecord()));
    }

    static List<DepartmentFigures.Item> itemsFrom(Map<String, ExtractedValue> acceptedFields, List<String> partOrder) {
        Map<ItemKey, String> categories = new HashMap<>();
        Map<ItemKey, Integer> inactiveCounts = new HashMap<>();
        Map<RowKey, Map<String, ExtractedValue>> rows = new LinkedHashMap<>();
        for (Map.Entry<String, ExtractedValue> entry : acceptedFields.entrySet()) {
            String path = entry.getKey();
            ExtractedValue value = entry.getValue();
            Matcher category = ITEM_CATEGORY.matcher(path);
            if (category.matches()) {
                textOf(value).ifPresent(text -> categories.put(new ItemKey(category.group(1), Integer.parseInt(category.group(2))), text));
                continue;
            }
            Matcher status = DETAIL_STATUS.matcher(path);
            if (status.matches()) {
                if (!ACTIVE_STATUS.equals(textOf(value).orElse(""))) {
                    inactiveCounts.merge(new ItemKey(status.group(1), Integer.parseInt(status.group(2))), 1, Integer::sum);
                }
                continue;
            }
            Matcher field = ITEM_FIELD.matcher(path);
            if (field.matches()) {
                RowKey rowKey = new RowKey(field.group(1), Integer.parseInt(field.group(2)), Integer.parseInt(field.group(3)));
                rows.computeIfAbsent(rowKey, ignored -> new HashMap<>()).put(field.group(4), value);
            }
        }
        return rows.entrySet().stream()
                .sorted(Comparator
                        .<Map.Entry<RowKey, Map<String, ExtractedValue>>>comparingInt(e -> partRank(e.getKey().part(), partOrder))
                        .thenComparing(e -> e.getKey().part())
                        .thenComparingInt(e -> e.getKey().item())
                        .thenComparingInt(e -> e.getKey().row()))
                .map(entry -> toItem(entry.getKey(), entry.getValue(), categories, inactiveCounts))
                .toList();
    }

    private static DepartmentFigures.Item toItem(RowKey key, Map<String, ExtractedValue> cells, Map<ItemKey, String> categories,
            Map<ItemKey, Integer> inactiveCounts) {
        ItemKey itemKey = new ItemKey(key.part(), key.item());
        return new DepartmentFigures.Item(key.part(), Optional.ofNullable(categories.get(itemKey)),
                textOf(cells.get("informationCode")), textOf(cells.get("informationDescription")),
                textOf(cells.get("informationSource")), textOf(cells.get("count")), moneyOf(cells.get("amount")),
                inactiveCounts.getOrDefault(itemKey, 0));
    }

    private static int partRank(String part, List<String> partOrder) {
        int index = partOrder.indexOf(part);
        return index >= 0 ? index : Integer.MAX_VALUE;
    }

    private static Optional<String> textOf(ExtractedValue value) {
        return value instanceof ExtractedValue.TextRead text ? Optional.of(text.text()) : Optional.empty();
    }

    private static Optional<Money> moneyOf(ExtractedValue value) {
        return value instanceof ExtractedValue.MoneyRead money ? Optional.of(money.amount()) : Optional.empty();
    }

    private record ItemKey(String part, int item) {
    }

    private record RowKey(String part, int item, int row) {
    }
}
