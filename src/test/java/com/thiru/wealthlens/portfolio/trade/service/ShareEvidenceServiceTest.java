package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidenceRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidenceRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** The refusals that rest on what the entry is (W-857); those on the history's own days are in {@code ShareEvidenceIntegrationTest}. */
@ExtendWith(MockitoExtension.class)
class ShareEvidenceServiceTest {

    private static final String EMAIL = "trader@example.com";
    private static final LocalDate BOUGHT_ON = LocalDate.of(2015, 6, 10);
    private static final ShareEvidence HISTORY = new ShareEvidence(null,
            new ShareEvidence.AcquisitionHistory(BOUGHT_ON, null, null, ShareEvidence.Choice.ACTUAL_COST, null, null));

    @Mock
    private HoldingLedger ledger;
    @Mock
    private HoldingKeyLock locks;
    @Mock
    private EntityManager entities;
    @Mock
    private InstrumentService instruments;
    @Mock
    private TradeOutcomeRepository outcomes;
    @Mock
    private SaleSourceLinks saleSourceLinks;
    @Mock
    private ApplicationEventPublisher events;
    @InjectMocks
    private ShareEvidenceService service;

    @Test
    void record_whenTheEntryIsAMoveBetweenBrokers_sendsToThePurchase() {
        // When / Then
        assertThat(refusal(new HoldingEntry.Transfer(new CustodyTransferEntity()))).isEqualTo(new ShareEvidenceRefusal(Reason.MOVED_BETWEEN_BROKERS));
    }

    @Test
    void record_whenTheTradeIsRemovedOrIsNoCompanyShare_saysSo() {
        // Given — a purchase on the history's own day, of a stock with no kind on file
        TransactionEntity purchase = new TransactionEntity();
        purchase.setTransactionType(TransactionType.BUY);
        purchase.setTransactionDate(BOUGHT_ON);

        // When / Then
        assertThat(refusal(new HoldingEntry.Trade(purchase, Optional.empty()))).isEqualTo(new ShareEvidenceRefusal(Reason.NOT_A_COMPANY_SHARE));
        purchase.setVoidedAt(LocalDateTime.of(2026, 12, 29, 0, 0));
        assertThat(refusal(new HoldingEntry.Trade(purchase, Optional.empty()))).isEqualTo(new ShareEvidenceRefusal(Reason.NOT_A_LIVE_TRADE));
    }

    @Test
    void record_whenTheCreditTakesNoHistory_saysWhy() {
        // Given
        SecurityMovementEntity credit = new SecurityMovementEntity();
        credit.setDirection(MovementDirection.CREDIT);
        credit.setReasonCode(MovementReasonCode.IPO_CREDIT);

        // When / Then
        assertThat(refusal(new HoldingEntry.Movement(credit))).isEqualTo(new ShareEvidenceRefusal(Reason.CREDIT_KIND_NOT_TAKEN));
        credit.setReasonCode(MovementReasonCode.OPENING_POSITION);
        credit.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        assertThat(refusal(new HoldingEntry.Movement(credit))).isEqualTo(new ShareEvidenceRefusal(Reason.OPENING_DAY_NOT_EXACT));
        credit.setDirection(MovementDirection.DEBIT);
        assertThat(refusal(new HoldingEntry.Movement(credit))).isEqualTo(new ShareEvidenceRefusal(Reason.NOT_A_LIVE_CREDIT));
    }

    private Object refusal(HoldingEntry entry) {
        when(ledger.entryOf(EMAIL, "e-1")).thenReturn(Optional.of(entry));
        return RefusalFacts.of(() -> service.record(EMAIL, "e-1", HISTORY));
    }
}
