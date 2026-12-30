package com.thiru.wealthlens.portfolio.importing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.importing.dto.ImportRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** A refusal that gains its file row keeps the reason it carries (W-824, W-825). */
@ExtendWith(MockitoExtension.class)
class BrokerCreditImportTest {

    private static final LocalDate CREDITED = LocalDate.of(2025, 5, 1);
    private static final BrokerCredit CREDIT = new BrokerCredit(16, "IPOCO", InstrumentAliasKind.BROKER_SYMBOL, "IPOCO",
            LocalDate.of(2025, 5, 2), 12, 250, MovementReasonCode.IPO_CREDIT, AssetType.EQUITY);

    @Mock
    private InstrumentAliasService instrumentAliasService;
    @Mock
    private StockRenameService stockRenameService;
    @Mock
    private HeldTradeService heldTradeService;
    @Mock
    private SecurityMovementService securityMovementService;
    @Mock
    private SecurityMovementRepository securityMovementRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private HoldingKeyLock holdingKeyLock;
    @InjectMocks
    private BrokerCreditImport creditImport;

    @Test
    void requireCurrentCode_whenTheStockWasRenamed_saysSoWithTheRow() {
        // Given
        doThrow(TradeRefusal.of(TradeRefusalReason.STOCK_RENAMED, "OLDCO was renamed")).when(stockRenameService).requireCurrentCode("OLDCO");

        // When / Then
        assertThat(RefusalFacts.of(() -> creditImport.requireCurrentCode(16, "OLDCO"))).isEqualTo(new ImportRefusal(
                ImportRefusal.Reason.STOCK_RENAMED, Optional.of(16), Optional.of("OLDCO"), Optional.empty(), List.of()));
    }

    @Test
    void requireCurrentCode_whenTheRenamesFormALoop_refusesWithTheSentenceAlone() {
        // Given — a fault in the stored renames, which is an admin's to correct
        doThrow(new IllegalArgumentException("form a loop")).when(stockRenameService).requireCurrentCode("OLDCO");

        // When / Then
        assertThatThrownBy(() -> creditImport.requireCurrentCode(16, "OLDCO")).isInstanceOf(BadRequestException.class)
                .isNotInstanceOf(ExplainedRefusalException.class).hasMessage("Row 16: form a loop");
    }

    @Test
    void rows_whenTheStockHasNoIsinOnTheCreditDate_saysSoWithTheRowStockAndDay() {
        // Given
        when(instrumentAliasService.stockCodeOf(any(), any(), any())).thenReturn(Optional.of("IPOCO"));
        when(instrumentAliasService.tradedIsin("IPOCO", CREDITED, Optional.empty())).thenThrow(new BadRequestException("no ISIN"));

        // When / Then
        assertThat(RefusalFacts.of(this::rows)).isEqualTo(new ImportRefusal(ImportRefusal.Reason.ISIN_NOT_ON_FILE, Optional.of(16),
                Optional.of("IPOCO"), Optional.of(CREDITED), List.of()));
    }

    @Test
    void recordUnderLock_whenTheMovementIsRefused_keepsTheMovementsOwnReason() {
        // Given
        when(instrumentAliasService.stockCodeOf(any(), any(), any())).thenReturn(Optional.of("IPOCO"));
        when(instrumentAliasService.tradedIsin("IPOCO", CREDITED, Optional.empty())).thenReturn("INE000B01011");
        when(securityMovementService.record(any(), any())).thenThrow(EntryRefusal.of(EntryRefusalReason.CORPORATE_ACTION_DUE, "due"));
        List<BrokerCreditImport.CreditRow> rows = rows();

        // When / Then
        assertThat(RefusalFacts.of(() -> creditImport.recordUnderLock(UserMail.from("credit@example.com"), "file.xlsx", rows)))
                .isEqualTo(new EntryRefusal(EntryRefusalReason.CORPORATE_ACTION_DUE, List.of(), List.of()));
    }

    private List<BrokerCreditImport.CreditRow> rows() {
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setId("h-1");
        return creditImport.rows(BrokerName.ZERODHA, holder, List.of(CREDIT), Map.of("IPOCO", CREDITED));
    }
}
