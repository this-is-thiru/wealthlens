package com.thiru.wealthlens.taxengine.rules.generated;

import com.thiru.wealthlens.taxengine.rules.id.NodeId;

/**
 * GENERATED — do not edit. Source: {@code src/main/resources/rulepacks/&#42;&#42;/*.json}.
 *
 * <p>Every node in the timeline's pipeline catalogue. A node referenced from Java
 * is referenced by constant, so a slot renamed in the timeline breaks its callers
 * at compile time rather than as an empty value at run time.
 *
 * <p>Regenerate with {@code ./mvnw test -pl backend -Dtest=GeneratedConstantsTest
 * -Dtaxengine.rules.regenerate=true}. {@code GeneratedConstantsTest} fails if this file and the
 * packs disagree, so a stale copy cannot survive a build.
 */
public final class NodeIds {

    public static final NodeId ADVANCE_TAX = new NodeId("advance.tax");
    public static final NodeId BUSINESS_INCOME = new NodeId("business.income");
    public static final NodeId CAPITALGAINS_INCOME = new NodeId("capitalgains.income");
    public static final NodeId CHAPTERVIII = new NodeId("chapterviii");
    public static final NodeId CREDITS = new NodeId("credits");
    public static final NodeId EMPLOYER_CONTRIB_CHARGES = new NodeId("employer.contrib.charges");
    public static final NodeId GTI = new NodeId("gti");
    public static final NodeId HOUSEPROPERTY_INCOME = new NodeId("houseproperty.income");
    public static final NodeId INPUTS_COMPONENTS = new NodeId("inputs.components");
    public static final NodeId INTEREST_AND_FEES = new NodeId("interest.and.fees");
    public static final NodeId OTHERSOURCES_INCOME = new NodeId("othersources.income");
    public static final NodeId ROUND_NETPAYABLE = new NodeId("round.netpayable");
    public static final NodeId ROUND_TOTALINCOME = new NodeId("round.totalincome");
    public static final NodeId SALARY_BASE = new NodeId("salary.base");
    public static final NodeId SALARY_DEDUCTIONS = new NodeId("salary.deductions");
    public static final NodeId SALARY_EXEMPTIONS = new NodeId("salary.exemptions");
    public static final NodeId SALARY_GROSS = new NodeId("salary.gross");
    public static final NodeId SALARY_INCOME = new NodeId("salary.income");
    public static final NodeId SALARY_INCOMEBEFORETRAVEL = new NodeId("salary.incomebeforetravel");
    public static final NodeId SALARY_MEDICALTRAVEL = new NodeId("salary.medicaltravel");
    public static final NodeId SALARY_MONETARYINCOME = new NodeId("salary.monetaryincome");
    public static final NodeId SALARY_PERQUISITES = new NodeId("salary.perquisites");
    public static final NodeId SALARY_RETIREMENT = new NodeId("salary.retirement");
    public static final NodeId SETOFF = new NodeId("setoff");
    public static final NodeId TAX_AFTERREBATE = new NodeId("tax.afterrebate");
    public static final NodeId TAX_BALANCE = new NodeId("tax.balance");
    public static final NodeId TAX_BYBASIS = new NodeId("tax.bybasis");
    public static final NodeId TAX_CESS = new NodeId("tax.cess");
    public static final NodeId TAX_NETPAYABLE = new NodeId("tax.netpayable");
    public static final NodeId TAX_RELIEF_ARREARS = new NodeId("tax.relief.arrears");
    public static final NodeId TAX_SURCHARGE = new NodeId("tax.surcharge");
    public static final NodeId TOTALINCOME = new NodeId("totalincome");

    private NodeIds() {
    }
}
