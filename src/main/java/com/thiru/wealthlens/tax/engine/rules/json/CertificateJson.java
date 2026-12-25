package com.thiru.wealthlens.tax.engine.rules.json;

import com.thiru.wealthlens.tax.engine.rules.filing.CertificateAgreement;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateCell;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateChecks;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateComparison;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateField;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateIdentity;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateIncomeMapping;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificatePart;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateSectionCode;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateTable;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateTerm;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateValueKind;
import com.thiru.wealthlens.tax.engine.rules.filing.ComparedTotal;
import com.thiru.wealthlens.tax.engine.rules.filing.TableColumn;
import com.thiru.wealthlens.tax.engine.rules.filing.TableTotal;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateFact;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * The certificates an employer or bank issues (W-126a): {@code certificates} in a year's {@code forms/itr-forms.json},
 * written only when the year has one, and each version of a {@code forms/certificates/<CODE>.json} file on the timeline.
 * A property the reader does not know is refused ({@link PackJson#readWhole}), so a misspelt key cannot drop a label silently.
 */
public final class CertificateJson {

    private CertificateJson() {
    }

    /** The year's certificates, by code; none where the file has no {@code certificates}. */
    public static Map<CertificateCode, CertificateSpec> certificates(JsonNode root, String path) {
        Map<CertificateCode, CertificateSpec> byCode = new LinkedHashMap<>();
        for (CertificateSpec spec : PackJson.arrayOrEmpty(root, "certificates", path, e -> certificate(e.node(), e.path()))) {
            if (byCode.put(spec.code(), spec) != null) {
                throw new PackValidationException(path + " defines certificate " + spec.code() + " twice");
            }
        }
        return byCode;
    }

    /** One certificate, as a year holds it. */
    public static CertificateSpec certificate(JsonNode node, String path) {
        return PackJson.readWhole(Map.of(path, node), () -> spec(node, path));
    }

    private static CertificateSpec spec(JsonNode node, String path) {
        CertificateCode code = PackJson.construct(path, () -> new CertificateCode(PackJson.text(node, "id", path)));
        String where = path + " (" + code + ")";
        return PackJson.construct(where, () -> new CertificateSpec(code, PackJson.text(node, "title", where),
                PackJson.array(node, "parts", where, e -> part(e.node(), e.path())),
                PackJson.array(node, "fields", where, e -> field(e.node(), e.path())),
                PackJson.arrayOrEmpty(node, "tables", where, e -> table(e.node(), e.path())),
                new CertificateChecks(PackJson.arrayOrEmpty(node, "identities", where, e -> identity(e.node(), e.path())),
                        PackJson.arrayOrEmpty(node, "agreements", where, e -> agreement(e.node(), e.path())),
                        PackJson.arrayOrEmpty(node, "comparisons", where, e -> comparison(e.node(), e.path()))),
                PackJson.arrayOrEmpty(node, "incomeMappings", where, e -> incomeMapping(e.node(), e.path())),
                PackJson.arrayOrEmpty(node, "codes", where, e -> sectionCode(e.node(), e.path())),
                PackJson.arrayOrEmpty(node, "finalBookingStatuses", where, e -> e.node().asString()),
                ValueJson.provenance(PackJson.object(node, "provenance", where), where + ".provenance")));
    }

    private static CertificateSectionCode sectionCode(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateSectionCode(
                PackJson.text(node, "code", path),
                PackJson.text(node, "section", path),
                PackJson.text(node, "description", path),
                PackJson.optionalText(node, "certifiedBy", path).map(CertificateCode::new)));
    }

    private static CertificateIncomeMapping incomeMapping(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateIncomeMapping(
                PackJson.optionalText(node, "informationCode", path),
                PackJson.optionalText(node, "category", path),
                PackJson.text(node, "otherSourceKind", path),
                new RuleId(PackJson.text(node, "rule", path))));
    }

    private static CertificateIdentity identity(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateIdentity(cell(PackJson.object(node, "target", path), path + ".target"),
                PackJson.array(node, "terms", path, e -> PackJson.construct(e.path(), () -> new CertificateTerm(
                        cell(e.node(), e.path()), PackJson.integer(e.node(), "sign", e.path())))),
                PackJson.integer(node, "page", path)));
    }

    private static CertificateAgreement agreement(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateAgreement(PackJson.text(node, "printed", path), PackJson.text(node, "near", path),
                PackJson.money(node, "tolerance", path), PackJson.text(node, "basis", path)));
    }

    private static CertificateComparison comparison(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateComparison(PackJson.text(node, "printed", path),
                PackJson.optionalText(node, "column", path), PackJson.optionalText(node, "node", path).map(NodeId::new),
                PackJson.optionalText(node, "total", path).map(ComparedTotal::valueOf), PackJson.optionalText(node, "reason", path),
                PackJson.optionalText(node, "whenHigher", path), PackJson.optionalText(node, "whenLower", path)));
    }

    private static CertificateTable table(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateTable(PackJson.text(node, "path", path),
                PackJson.arrayOrEmpty(node, "title", path, e -> e.node().asString()),
                PackJson.array(node, "columns", path, e -> column(e.node(), e.path())),
                PackJson.optionalObject(node, "total", path).map(total -> total(total, path + ".total")),
                PackJson.integer(node, "page", path)));
    }

    private static TableColumn column(JsonNode node, String path) {
        return PackJson.construct(path, () -> new TableColumn(PackJson.text(node, "heading", path), PackJson.text(node, "key", path),
                PackJson.enumValue(node, "kind", path, CertificateValueKind.class), PackJson.optionalText(node, "group", path),
                PackJson.arrayOrEmpty(node, "captions", path, e -> e.node().asString())));
    }

    /** A total cell is an object naming the columns it spans, so a merged cell reads as one. */
    private static TableTotal total(JsonNode node, String path) {
        return PackJson.construct(path, () -> new TableTotal(PackJson.text(node, "label", path),
                PackJson.array(node, "cells", path, e -> PackJson.array(e.node(), "columns", e.path(), c -> c.node().asString()))));
    }

    private static CertificateCell cell(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateCell(PackJson.text(node, "line", path),
                PackJson.optionalText(node, "column", path)));
    }

    private static CertificatePart part(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificatePart(PackJson.text(node, "path", path),
                PackJson.text(node, "heading", path)));
    }

    private static CertificateField field(JsonNode node, String path) {
        return PackJson.construct(path, () -> new CertificateField(PackJson.text(node, "path", path),
                PackJson.optionalText(node, "row", path), PackJson.text(node, "label", path),
                PackJson.enumValue(node, "kind", path, CertificateValueKind.class),
                PackJson.arrayOrEmpty(node, "columns", path, e -> e.node().asString()),
                PackJson.optionalBool(node, "repeating", path).orElse(false), PackJson.integer(node, "page", path),
                PackJson.optionalText(node, "fact", path).map(CertificateFact::new)));
    }
}
