package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * What names an instrument, over a real database (W-440b, D-1055): each value a file writes names one stock code, never two; a second
 * identical list writes nothing; a value is kept exactly as the file writes it; a code has one ISIN a day (W-521). The owner states them
 * by confirming the instrument ({@code InstrumentIntegrationTest}). ISINs and codes here are made up.
 */
class InstrumentAliasIntegrationTest extends AbstractIntegrationTest {

    private static final String ISIN = "INE000A01011";
    private static final String NEXT_ISIN = "INE000A01029";

    @Autowired
    private InstrumentAliasService service;

    @Autowired
    private InstrumentAliasRepository instrumentAliasRepository;

    private static InstrumentAliasRequest isin(String value, String stockCode, String from, String to) {
        return new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, value, stockCode, from == null ? null : LocalDate.parse(from),
                to == null ? null : LocalDate.parse(to));
    }

    @BeforeEach
    void putTheCodesOnFile() {
        Stream.of("ACME", "ACMENEW", "ACMEINFRA", "BETA", "OTHER").forEach(code -> putOnFile(code, AssetType.EQUITY));
    }

    @Test
    void register_whenTheCodeIsNotOnFile_refusesSinceNothingSaysWhatItIs() {
        // When / Then
        assertRefused(List.of(isin(ISIN, "NOWHERE", null, null)), "Not on file: NOWHERE");
    }

    private static InstrumentAliasRequest named(InstrumentAliasKind kind, BrokerName broker, String value, String stockCode) {
        return new InstrumentAliasRequest(kind, broker, value, stockCode, null, null);
    }

    private void assertRefused(List<InstrumentAliasRequest> aliases, String... named) {
        long before = instrumentAliasRepository.count();
        assertThatThrownBy(() -> service.register(aliases)).isInstanceOf(BadRequestException.class).hasMessageContainingAll(named);
        assertThat(instrumentAliasRepository.count()).isEqualTo(before);
    }

    @Test
    void register_whenSentTwice_writesEachOnce() {
        // Given — a symbol is the broker's own, so two brokers may write one name for different instruments
        List<InstrumentAliasRequest> aliases = List.of(isin(ISIN, "ACME", null, null),
                named(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME LTD", "ACME"),
                named(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.UPSTOX, "ACME LTD", "ACMEINFRA"));

        // When
        service.register(aliases);
        service.register(aliases);

        // Then
        assertThat(instrumentAliasRepository.findAll()).extracting(alias -> alias.getValue() + ">" + alias.getStockCode())
                .containsExactlyInAnyOrder(ISIN + ">ACME", "ACME LTD>ACME", "ACME LTD>ACMEINFRA");
    }

    @Test
    void register_whenAValueWouldNameTwoCodes_refusesTheWholeList() {
        // Given
        service.register(List.of(isin(ISIN, "ACME", null, null)));

        // When / Then — on file, a new alias first so a list half written would show; then within one list
        assertRefused(List.of(named(InstrumentAliasKind.SCRIP_CODE, BrokerName.UPSTOX, "500000", "ACME"), isin(ISIN, "ACMENEW", null, null)),
                ISIN, "ACME", "ACMENEW");
        assertRefused(List.of(isin(NEXT_ISIN, "BETA", null, null), isin(NEXT_ISIN, "OTHER", null, null)), "OTHER");
    }

    @Test
    void register_whenAValueIsNotOfItsShape_refusesIt() {
        // When / Then — an ISIN is the instrument's everywhere, a symbol some broker's; lower case, eleven characters, a letter last
        assertRefused(List.of(named(InstrumentAliasKind.ISIN, BrokerName.ZERODHA, ISIN, "ACME")), "broker");
        assertRefused(List.of(named(InstrumentAliasKind.BROKER_SYMBOL, null, "ACME LTD", "ACME")), "broker");
        for (String wrong : List.of("ine000a01011", "INE000A0101", "INE000A0101X")) {
            assertRefused(List.of(isin(wrong, "ACME", null, null)), wrong);
        }
        assertRefused(List.of(named(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, " ACME", "ACME")), "space");
        assertRefused(List.of(named(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME", "ACME ")), "space");
    }

    @Test
    void register_whenTwoIsinsOfACodeShareADay_refusesNamingBoth() {
        // Given — 2024-06-01 would be in both; then the days meet without sharing one
        assertRefused(List.of(isin(ISIN, "ACME", null, "2024-06-01"), isin(NEXT_ISIN, "ACME", "2024-06-01", null)), NEXT_ISIN);

        // When
        service.register(List.of(isin(ISIN, "ACME", null, "2024-05-31"), isin(NEXT_ISIN, "ACME", "2024-06-01", null)));

        // Then
        assertThat(instrumentAliasRepository.findAll()).extracting(InstrumentAliasEntity::getValidTo)
                .containsExactlyInAnyOrder(LocalDate.of(2024, 5, 31), null);
        assertRefused(List.of(isin("INE000A01037", "ACME", null, null)), "INE000A01037");
    }

    @Test
    void register_whenTheDaysAreOutOfOrderDifferOrAreABrokersValues_refusesIt() {
        // Given
        service.register(List.of(isin(ISIN, "ACME", null, null)));

        // When / Then
        assertRefused(List.of(isin(ISIN, "ACME", null, "2024-05-31")), ISIN, "2024-05-31");
        assertRefused(List.of(isin(NEXT_ISIN, "BETA", "2024-06-01", "2024-05-31")), "2024-06-01");
        assertRefused(List.of(new InstrumentAliasRequest(InstrumentAliasKind.BROKER_SYMBOL, BrokerName.FYERS, "ACME LTD", "ACME",
                LocalDate.of(2024, 6, 1), null)), "ACME LTD");
    }
}
