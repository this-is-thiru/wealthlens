package com.thiru.wealthlens.portfolio.calculator.service;

import static java.math.BigDecimal.ZERO;
import static java.math.MathContext.DECIMAL128;

import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRefusal.Reason;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Extra;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanRequest.Frequency;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse.Comparison;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse.Payment;
import com.thiru.wealthlens.portfolio.calculator.dto.LoanResponse.Summary;
import com.thiru.wealthlens.shared.util.money.RupeeAmount;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Amortizes each scenario with the same payment rules so that savings reconcile to the quoted totals. */
@Service
public class LoanCalculator {

    public LoanResponse calculate(LoanRequest request) {
        LoanTerms terms = LoanTerms.solve(request);
        List<Payment> schedule = payments(terms, Optional.empty());
        Summary loan = summarize(terms, schedule);
        var changes = request.changes();
        Optional<Comparison> extra = Optional.ofNullable(changes.extra()).map(change -> {
            if (change.frequency() == Frequency.ONCE && (change.month() == null || change.month() > loan.months())) {
                throw LoanRefusal.of(Reason.EXTRA_PAYMENT_OUTSIDE_LOAN, "Give an extra.month within the loan for a one-time payment");
            }
            return compare(loan, terms, Optional.of(change));
        });
        List<Comparison> lengths = changes.otherMonths().stream()
                .map(months -> LoanTerms.forLength(terms.principal(), terms.annualPercent(), months))
                .map(other -> compare(loan, other, Optional.empty())).toList();
        List<Comparison> rates = changes.otherRates().stream()
                .map(rate -> LoanTerms.forLength(terms.principal(), rate, loan.months()))
                .map(other -> compare(loan, other, Optional.empty())).toList();
        return new LoanResponse(loan, schedule, extra, lengths, rates);
    }

    private static Comparison compare(Summary base, LoanTerms terms, Optional<Extra> extra) {
        Summary other = summarize(terms, payments(terms, extra));
        return new Comparison(other, base.totalInterest().subtract(other.totalInterest()), base.months() - other.months());
    }

    private static Summary summarize(LoanTerms terms, List<Payment> schedule) {
        BigDecimal total = schedule.stream().map(Payment::amountPaid).reduce(ZERO, BigDecimal::add);
        BigDecimal principal = paise(terms.principal());
        return new Summary(principal, LoanTerms.quotedPercent(terms.annualPercent()), schedule.size(),
                terms.payment(), total, total.subtract(principal), schedule.getLast().amountPaid());
    }

    private static List<Payment> payments(LoanTerms terms, Optional<Extra> extra) {
        BigDecimal rate = terms.monthlyRate();
        BigDecimal balance = terms.principal();
        List<Payment> schedule = new ArrayList<>();
        for (int month = 1; month <= terms.months(); month++) {
            BigDecimal due = balance.add(balance.multiply(rate, DECIMAL128), DECIMAL128);
            BigDecimal payment = terms.payment().add(extraPayment(extra, month));
            // Close a fixed term exactly even when the inverse solve leaves a sub-paisa residual.
            boolean fixedEnd = month == terms.months();
            if (fixedEnd && paise(due).compareTo(payment) > 0) {
                if (month == LoanTerms.MAX_MONTHS) {
                    throw LoanRefusal.of(Reason.LOAN_TOO_LONG, "The loan would exceed 1200 months");
                }
                throw new IllegalArgumentException("The closing payment did not settle");
            }
            BigDecimal paid = fixedEnd ? due : payment.min(due);
            BigDecimal remaining = due.subtract(paid);
            BigDecimal principal = paise(balance).subtract(paise(remaining));
            schedule.add(new Payment(month, paise(paid), paise(paid).subtract(principal), principal, paise(remaining)));
            if (remaining.signum() == 0) {
                break;
            }
            balance = remaining;
        }
        return schedule;
    }

    private static BigDecimal extraPayment(Optional<Extra> extra, int month) {
        if (extra.isEmpty()) {
            return ZERO;
        }
        Extra change = extra.get();
        boolean applies = switch (change.frequency()) {
            case MONTHLY -> true;
            case YEARLY -> month % 12 == 0;
            case ONCE -> month == change.month();
        };
        return applies ? change.amount() : ZERO;
    }

    private static BigDecimal paise(BigDecimal amount) {
        return RupeeAmount.rounded(amount).amount();
    }
}
