package com.thiru.wealthlens.portfolio.trade.dto.enums;

import org.springframework.modulith.NamedInterface;

/**
 * How a payment towards a property's price was made, as its owner entered it (W-088g6b). A fact only: which modes let a
 * land sale's stamp duty value on the date of its agreement be taken is the tax side's rule data, each year's list read
 * from the Act and the Rules (2025 s.66(32) and Income-tax Rules, 2026 r.48; 1961 s.50C(1) second proviso and Income-tax
 * Rules, 1962 r.6ABBA), never decided here.
 */
@NamedInterface(name = "gains", propagate = false)
public enum PaymentMode {
    /** An account payee cheque (2025 s.66(32); 1961 s.50C(1) second proviso). */
    ACCOUNT_PAYEE_CHEQUE,
    /** An account payee bank draft (2025 s.66(32); 1961 s.50C(1) second proviso). */
    ACCOUNT_PAYEE_BANK_DRAFT,
    /** The electronic clearing system through a bank account (2025 s.66(32); 1961 s.50C(1) second proviso). */
    ELECTRONIC_CLEARING_SYSTEM,
    /** A credit card (Rules 2026 r.48(a); Rules 1962 r.6ABBA(a)). */
    CREDIT_CARD,
    /** A debit card (r.48(b); r.6ABBA(b)). */
    DEBIT_CARD,
    /** Net banking (r.48(c); r.6ABBA(c)). */
    NET_BANKING,
    /** IMPS, the Immediate Payment Service (r.48(d); r.6ABBA(d)). */
    IMPS,
    /** UPI, the Unified Payments Interface (r.48(e); r.6ABBA(e)). */
    UPI,
    /** RTGS, Real Time Gross Settlement (r.48(f); r.6ABBA(f)). */
    RTGS,
    /** NEFT, National Electronic Funds Transfer (r.48(g); r.6ABBA(g)). */
    NEFT,
    /** BHIM (Bharat Interface for Money) Aadhaar Pay (r.48(h); r.6ABBA(h)). */
    BHIM_AADHAAR_PAY,
    /**
     * The Central Bank Digital Currency as r.48(i) names it: a Tier-III full-KYC wallet, P-CBDC, or wholesale or
     * cross-border CBDC (D-1215 C3a).
     */
    CENTRAL_BANK_DIGITAL_CURRENCY,
    /** Cash. */
    CASH,
    /** Any other way, such as a cheque that is not account payee. */
    OTHER
}
