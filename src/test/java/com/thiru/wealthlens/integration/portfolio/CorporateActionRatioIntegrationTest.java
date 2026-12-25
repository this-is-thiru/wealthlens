package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSeederService;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A bonus's and a demerger's ratios are refused when the action is added, in words, rather than stored and failing at a user's
 * perform in Java's (W-381b). The ITC / ITC Hotels price ratio, 86.49:13.51, is the one {@code CorporateActionGapAuditIntegrationTest} uses.
 */
class CorporateActionRatioIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("RELIANCE", "ITC", "ITCHOTELS");
    }

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Autowired
    private CapitalGainsSummaryService capitalGainsSummaryService;

    @Autowired
    private ChargeSeederService chargeSeederService;

    private static CorporateActionDto bonusWithRatio(String ratio) {
        CorporateActionDto bonus = new CorporateActionDto();
        bonus.setStockCode("RELIANCE");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setRecordDate(LocalDate.of(2024, 1, 15));
        bonus.setExDate(LocalDate.of(2024, 1, 15));
        bonus.setAllotmentDate(LocalDate.of(2024, 1, 16));
        bonus.setRatio(ratio);
        return bonus;
    }

    private static CorporateActionDto demergerWith(String priceRatio, List<CorporateActionDto.DemergerStockDto> stocks) {
        CorporateActionDto demerger = new CorporateActionDto();
        demerger.setStockCode("ITC");
        demerger.setType(CorporateActionType.DEMERGER);
        demerger.setRecordDate(LocalDate.of(2025, 1, 6));
        demerger.setExDate(LocalDate.of(2025, 1, 6));
        demerger.setDemergerDetail(new CorporateActionDto.DemergerDetailDto("1:10", priceRatio, "ITC", "ITC", stocks));
        return demerger;
    }

    private static List<CorporateActionDto.DemergerStockDto> itcHotels() {
        return List.of(new CorporateActionDto.DemergerStockDto("ITCHOTELS", "ITC Hotels"));
    }

    @Test
    void addCorporateActionBonus_whenTheRatioIsNotWholeNumbers_refusesNamingTheForm() {
        // Given — stored before W-381b, it failed at a user's perform in Integer.parseInt's words
        CorporateActionDto bonus = bonusWithRatio("a:b");

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(bonus));

        // Then
        assertEquals("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was a:b",
                refused.getMessage());
        assertTrue(corporateActionRepository.findAll().isEmpty());
    }

    @Test
    void addCorporateActionBonus_whenTheRatioIsMissing_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto bonus = bonusWithRatio(null);

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(bonus));

        // Then
        assertEquals("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was missing",
                refused.getMessage());
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioIsNotPerCentsOfTheWholeCost_refusesNamingTheForm() {
        // Given — 4:1 would price the main lot at 400 % of its cost; 80:20.01 is 100.01 %; 0:100 leaves the main company nil
        for (String priceRatio : List.of("4:1", "80:20.01", "0:100", "a:b")) {
            CorporateActionDto demerger = demergerWith(priceRatio, itcHotels());

            // When
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> corporateActionService.addCorporateAction(demerger), priceRatio);

            // Then
            assertEquals("A demerger's price ratio is the per cent of cost each company keeps, main first, such as 86.49:13.51, adding"
                    + " up to 100, but it was " + priceRatio, refused.getMessage());
        }
        assertTrue(corporateActionRepository.findAll().isEmpty());
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioApportionsTheWholeCost_addsIt() {
        // Given — ITC / ITC Hotels, 86.49 + 13.51 = 100.00
        CorporateActionDto demerger = demergerWith("86.49:13.51", itcHotels());
        demerger.setPriority(1);

        // When
        String added = corporateActionService.addCorporateAction(demerger);

        // Then
        assertEquals("Corporate action: DEMERGER added successfully for stock: ITC", added);
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioIsMissing_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto demerger = demergerWith(null, itcHotels());

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(demerger));

        // Then
        assertEquals("A demerger's price ratio is the per cent of cost each company keeps, main first, such as 86.49:13.51, adding"
                + " up to 100, but it was missing", refused.getMessage());
    }

    @Test
    void addCorporateActionDemerger_whenNoStockIsNamed_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto demerger = demergerWith("86.49:13.51", null);

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(demerger));

        // Then
        assertEquals("A demerger names the stock it allots, but none was given", refused.getMessage());
    }

    @Test
    void performCorporateActions_whenDemergerSplitsALot_apportionsBuyChargesAndBreakupAcrossBothLots() {
        // Given — 100 ITC bought at ₹1,000 on a Zerodha-priced day with ₹10 misc, demerged 1:10 at 86.49:13.51 (W-474)
        chargeSeederService.seed("test");
        String email = "demerger-charges@example.com";
        UserMail user = UserMail.from(email);
        AssetRequest buy = trade(TransactionType.BUY, "ITC", "ITC", 100.0, 1000.0, LocalDate.of(2025, 5, 1), 10.0);
        portfolioService.addTransactionV2(user, buy);

        AssetEntity before = portfolioRepository.findByEmail(email).getFirst();
        double originalBroker = before.getBrokerCharges();
        assertTrue(originalBroker > 0, "Zerodha rate card should price the buy");

        CorporateActionDto demerger = demergerWith("86.49:13.51", itcHotels());
        demerger.setRecordDate(LocalDate.of(2025, 6, 2));
        demerger.setExDate(LocalDate.of(2025, 6, 2));
        demerger.setPriority(1);
        corporateActionService.addCorporateAction(demerger);

        // When — perform the demerger, then sell both the parent and the demerged lots
        corporateActionService.performPendingCorporateActions(email,
                new CorporateActionPerformDto("APRIL", 2025, BrokerName.ZERODHA), false);

        List<AssetEntity> lots = portfolioRepository.findByEmail(email);
        AssetEntity parent = lots.stream().filter(a -> "ITC".equals(a.getStockCode())).findFirst().orElseThrow();
        AssetEntity child = lots.stream().filter(a -> "ITCHOTELS".equals(a.getStockCode())).findFirst().orElseThrow();

        // Then — buy broker and misc charges split across parent and child and sum to the original
        assertTrue(child.getBrokerCharges() > 0, "demerged lot must carry its 13.51% share of buy charges");
        assertMoney(originalBroker, TMoney.add(parent.getBrokerCharges(), child.getBrokerCharges()));
        assertMoney(1.35, child.getMiscCharges());
        assertMoney(8.65, parent.getMiscCharges());

        // Selling both lots records apportioned buy breakdowns and capital-gains summary accepts both without refusal
        portfolioService.addTransactionV2(user, trade(TransactionType.SELL, "ITC", "ITC", 100.0, 900.0,
                LocalDate.of(2025, 6, 10), 0.0));
        portfolioService.addTransactionV2(user, trade(TransactionType.SELL, "ITCHOTELS", "ITC Hotels", 10.0, 1500.0,
                LocalDate.of(2025, 6, 10), 0.0));

        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(email);
        TradeOutcomeEntity childOutcome = outcomes.stream()
                .filter(o -> "ITCHOTELS".equals(o.getStockCode())).findFirst().orElseThrow();
        assertFalse(childOutcome.getBuyChargeBreakup().isEmpty(), "demerged sale must carry its buy charge breakdown");
        assertMoney(child.getBrokerCharges(), childOutcome.getBuyBrokerCharges());
        assertMoney(1.35, childOutcome.getBuyMiscCharges());

        CapitalGainsSummary summary = capitalGainsSummaryService.summaryFor(email, "2025-2026", ownTrades(email));
        assertEquals(2, summary.buckets().size());
    }

    @Test
    void performCorporateActions_whenDemergerAllotsShares_recordsAllotmentTransactionAndLinksNewLot() {
        // Given — 100 ITC @ ₹1,000 + ₹10 misc, demerger 1:10 & 86.49:13.51 on 2025-06-02 (W-476)
        chargeSeederService.seed("test");
        String email = "demerger-txn@example.com";
        UserMail user = UserMail.from(email);
        portfolioService.addTransactionV2(user,
                trade(TransactionType.BUY, "ITC", "ITC", 100.0, 1000.0, LocalDate.of(2025, 5, 1), 10.0));

        CorporateActionDto demerger = demergerWith("86.49:13.51", itcHotels());
        demerger.setRecordDate(LocalDate.of(2025, 6, 2));
        demerger.setExDate(LocalDate.of(2025, 6, 2));
        demerger.setPriority(1);
        corporateActionService.addCorporateAction(demerger);

        // When
        corporateActionService.performPendingCorporateActions(email,
                new CorporateActionPerformDto("APRIL", 2025, BrokerName.ZERODHA), false);

        // Then — allotment transaction recorded for ITCHOTELS and linked on the new lot
        AssetEntity child = portfolioRepository.findByEmail(email).stream()
                .filter(a -> "ITCHOTELS".equals(a.getStockCode())).findFirst().orElseThrow();
        List<TransactionEntity> childTxns = transactionRepository.findByEmail(email).stream()
                .filter(t -> "ITCHOTELS".equals(t.getStockCode())).toList();
        assertEquals(1, childTxns.size(), "demerger must record an allotment transaction for the new stock");
        TransactionEntity allotment = childTxns.getFirst();
        assertEquals(TransactionType.BUY, allotment.getTransactionType());
        assertEquals(CorporateActionType.DEMERGER, allotment.getCorporateActionType());
        assertEquals(LocalDate.of(2025, 6, 2), allotment.getTransactionDate());
        assertThat(allotment.getQuantity()).isEqualTo(10.0);
        assertMoney(1351.0, allotment.getPrice());
        assertMoney(13510.0, allotment.getTotalValue());
        assertMoney(child.getBrokerCharges(), allotment.getBrokerCharges());
        assertMoney(1.35, allotment.getMiscCharges());
        assertEquals(List.of(allotment.getId()), child.getBuyTransactionIds());
    }

    private static AssetRequest trade(TransactionType type, String code, String name, double qty, double price,
                                      LocalDate date, double miscCharges) {
        AssetRequest req = new AssetRequest();
        req.setTransactionType(type);
        req.setStockCode(code);
        req.setStockName(name);
        req.setExchangeName("NSE");
        req.setBrokerName(BrokerName.ZERODHA);
        req.setAssetType(AssetType.EQUITY);
        req.setSegment(TradeSegment.DELIVERY);
        req.setAccountHolder("Self");
        req.setQuantity(qty);
        req.setPrice(price);
        req.setTransactionDate(date);
        req.setMiscCharges(miscCharges);
        return req;
    }
}
