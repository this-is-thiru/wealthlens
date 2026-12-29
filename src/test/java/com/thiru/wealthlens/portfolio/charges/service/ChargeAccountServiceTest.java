package com.thiru.wealthlens.portfolio.charges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.DematAccountRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.DematAccountRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountChanges;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeAccountRequest;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeAccountRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The demat accounts an annual-maintenance charge is billed against.
 *
 * <p>A user may hold several with one broker, and the charge is levied per account — which is why
 * the account, not the user, is what gets billed.
 */
@ExtendWith(MockitoExtension.class)
class ChargeAccountServiceTest {

    private static final String EMAIL = "investor@example.com";
    private static final String DEMAT = "1208160000000001";

    @Mock
    private ChargeAccountRepository chargeAccountRepository;

    @Mock
    private AccountHolders accountHolders;

    @InjectMocks
    private ChargeAccountService service;

    @Test
    void register_whenTheAccountIsNew_savesItAsActive() {
        // Given
        givenHolder("own-id", Optional.empty());
        when(chargeAccountRepository.findByEmailAndBrokerNameAndDematAccountId(EMAIL, BrokerName.ZERODHA, DEMAT)).thenReturn(Optional.empty());
        when(chargeAccountRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        // When
        ChargeAccountEntity saved = service.register(EMAIL, request());

        // Then
        assertThat(saved.getDematAccountId()).isEqualTo(DEMAT);
        assertThat(saved.getAccountHolderId()).isEqualTo("own-id");
        assertThat(saved.getStatus()).isEqualTo(EntityStatus.ACTIVE);
    }

    @Test
    void register_whenTheAccountIsAlreadyRegistered_isRefusedAndChangesNothing() {
        // Given -- W-772: adding it again silently replaced its holder, plan and frequency
        givenHolder("own-id", Optional.empty());
        when(chargeAccountRepository.findByEmailAndBrokerNameAndDematAccountId(EMAIL, BrokerName.ZERODHA, DEMAT))
                .thenReturn(Optional.of(account(DEMAT)));

        // When / Then
        assertThatThrownBy(() -> service.register(EMAIL, request())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already registered");
        verify(chargeAccountRepository, never()).save(any());
    }

    @Test
    void change_whenTheAccountIsTheCallers_changesItAndKeepsWhatItWasBilled() {
        // Given -- resetting lastBilledThrough would silently levy every past cycle again
        ChargeAccountEntity existing = account(DEMAT);
        existing.setId("acct-1");
        existing.setLastBilledThrough(LocalDate.of(2025, 3, 31));
        existing.setBillingEvents(new ArrayList<>(List.of(new ChargeAccountEntity.BillingEvent(
                "row-1", LocalDate.of(2024, 4, 1), LocalDate.of(2025, 3, 31), LocalDate.of(2025, 4, 1), 300.0))));
        givenHolder("spouse-id", Optional.of("spouse-id"));
        when(chargeAccountRepository.findById("acct-1")).thenReturn(Optional.of(existing));
        when(chargeAccountRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        // When
        ChargeAccountEntity saved = service.change(EMAIL, "acct-1", changes());

        // Then
        assertThat(saved.getId()).isEqualTo("acct-1");
        assertThat(saved.getDematAccountId()).isEqualTo(DEMAT);
        assertThat(saved.getAccountHolderId()).isEqualTo("spouse-id");
        assertThat(saved.getAmcFrequency()).isEqualTo(AmcChargeFrequency.QUARTERLY);
        assertThat(saved.getPlanCode()).isEqualTo("PLAN_A");
        assertThat(saved.getOpenedOn()).isEqualTo(LocalDate.of(2023, 7, 1));
        assertThat(saved.getStatus()).isEqualTo(EntityStatus.INACTIVE);
        assertThat(saved.getLastBilledThrough()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(saved.getBillingEvents()).hasSize(1);
    }

    @Test
    void change_whenTheAccountIsAnotherUsers_isRefused() {
        // Given
        ChargeAccountEntity others = account(DEMAT);
        others.setEmail("other@example.com");
        when(chargeAccountRepository.findById("acct-9")).thenReturn(Optional.of(others));

        // When / Then
        assertThatThrownBy(() -> service.change(EMAIL, "acct-9", changes())).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no such demat account");
        verify(chargeAccountRepository, never()).save(any());
    }

    @Test
    void findByEmail_listsEveryAccountTheUserHolds() {
        List<ChargeAccountEntity> accounts = List.of(account(DEMAT), account("1208160000000002"));
        when(chargeAccountRepository.findByEmail(EMAIL)).thenReturn(accounts);

        assertThat(service.findByEmail(EMAIL)).isEqualTo(accounts);
    }



    @Test
    void deleteByEmail_removesEveryAccountForTheUser() {
        service.deleteByEmail(EMAIL);

        verify(chargeAccountRepository).deleteByEmail(EMAIL);
    }

    private void givenHolder(String holderId, Optional<String> asked) {
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setId(holderId);
        when(accountHolders.resolve(EMAIL, asked)).thenReturn(holder);
    }

    private static ChargeAccountRequest request() {
        return new ChargeAccountRequest(null, BrokerName.ZERODHA, DEMAT, null, LocalDate.of(2024, 4, 1), AmcChargeFrequency.ANNUALLY, null);
    }

    private static ChargeAccountChanges changes() {
        return new ChargeAccountChanges("spouse-id", "PLAN_A", LocalDate.of(2023, 7, 1), AmcChargeFrequency.QUARTERLY, EntityStatus.INACTIVE);
    }

    private static ChargeAccountEntity account(String dematAccountId) {
        ChargeAccountEntity account = new ChargeAccountEntity();
        account.setEmail(EMAIL);
        account.setBrokerName(BrokerName.ZERODHA);
        account.setDematAccountId(dematAccountId);
        account.setOpenedOn(LocalDate.of(2024, 4, 1));
        account.setAmcFrequency(AmcChargeFrequency.ANNUALLY);
        account.setStatus(EntityStatus.ACTIVE);
        return account;
    }

    @Test
    void registerAndChange_whenRefused_giveTheReasonAsACode() {
        // Given
        givenHolder("own-id", Optional.empty());
        when(chargeAccountRepository.findByEmailAndBrokerNameAndDematAccountId(EMAIL, BrokerName.ZERODHA, DEMAT))
                .thenReturn(Optional.of(account(DEMAT)));
        when(chargeAccountRepository.findById("acct-9")).thenReturn(Optional.empty());

        // When / Then
        assertThat(RefusalFacts.of(() -> service.register(EMAIL, request()))).isEqualTo(new DematAccountRefusal(Reason.ALREADY_REGISTERED));
        assertThat(RefusalFacts.of(() -> service.change(EMAIL, "acct-9", changes()))).isEqualTo(new DematAccountRefusal(Reason.NOT_ON_FILE));
    }
}
