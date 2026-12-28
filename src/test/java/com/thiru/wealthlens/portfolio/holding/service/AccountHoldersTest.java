package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AccountHolderRefusalReason;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.repository.AccountHolderRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** The account holder register (W-502a, D-1273): ids in, names matched only for spreadsheet cells, nothing named twice. */
@ExtendWith(MockitoExtension.class)
class AccountHoldersTest {

    private static final String EMAIL = "holder@example.com";

    @Mock
    private CorporateActionRepository corporateActionRepository;

    @Mock
    private AccountHolderRepository repository;

    @Mock
    private ApplicationEventPublisher events;

    private AccountHolders accountHolders;
    private final List<AccountHolderEntity> stored = new ArrayList<>();
    private AccountHolderEntity own;
    private AccountHolderEntity ravi;

    @BeforeEach
    void setUp() {
        accountHolders = new AccountHolders(repository, new ImportFileReads(corporateActionRepository), events, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        own = holder("own-id", "Self", true);
        ravi = holder("ravi-id", "Ravi Kumar", false);
        stored.addAll(List.of(own, ravi));
        lenient().when(repository.findByEmailAndOwnTrue(EMAIL)).thenReturn(Optional.of(own));
        lenient().when(repository.findByEmail(EMAIL)).thenAnswer(invocation -> List.copyOf(stored));
        lenient().when(repository.findByIdAndEmail(anyString(), eq(EMAIL))).thenAnswer(invocation -> stored.stream()
                .filter(holder -> holder.getId().equals(invocation.getArgument(0))).findFirst());
        lenient().when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static AccountHolderEntity holder(String id, String name, boolean isOwn) {
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setId(id);
        holder.setEmail(EMAIL);
        holder.setName(name);
        holder.setOwn(isOwn);
        return holder;
    }

    @Test
    void own_whenTheLoginHasNone_makesItCalledSelf() {
        // Given
        when(repository.findByEmailAndOwnTrue("new@example.com")).thenReturn(Optional.empty(), Optional.of(own));

        // When
        AccountHolderEntity made = accountHolders.own("new@example.com");

        // Then
        assertThat(made).isSameAs(own);
        verify(repository).createOwnUnlessPresent(anyString(), eq("new@example.com"), eq("Self"), any());
    }

    @Test
    void resolve_whenNoIdIsGiven_isTheLoginsOwn() {
        // When / Then
        assertThat(accountHolders.resolve(EMAIL, Optional.empty())).isSameAs(own);
        assertThat(accountHolders.resolve(EMAIL, Optional.of("  "))).isSameAs(own);
    }

    @Test
    void resolve_whenTheIdIsTheLogins_isThatHolder() {
        // When / Then
        assertThat(accountHolders.resolve(EMAIL, Optional.of(" ravi-id "))).isSameAs(ravi);
    }

    @Test
    void resolve_whenTheIdIsNotTheLogins_refusesWithoutRepeatingIt() {
        // When / Then
        assertThatThrownBy(() -> accountHolders.resolve(EMAIL, Optional.of("someone-elses-id")))
                .isInstanceOf(BadRequestException.class).hasMessage(AccountHolders.UNKNOWN)
                .hasMessageNotContaining("someone-elses-id")
                .extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.NOT_ON_FILE));
    }

    @Test
    void requireOnFile_whenTheIdIsNotTheLogins_refuses() {
        // When / Then
        accountHolders.requireOnFile(EMAIL, "ravi-id");
        assertThatThrownBy(() -> accountHolders.requireOnFile(EMAIL, "someone-elses-id"))
                .isInstanceOf(BadRequestException.class).hasMessage(AccountHolders.UNKNOWN);
    }

    @Test
    void apply_whenTheRequestNamesAnId_writesTheRegistersNameOnIt() {
        // Given
        AssetRequest request = new AssetRequest();
        request.setAccountHolderId("ravi-id");

        // When
        accountHolders.apply(EMAIL, request);

        // Then
        assertThat(request.getAccountHolderId()).isEqualTo("ravi-id");
        assertThat(request.getAccountHolder()).isEqualTo("Ravi Kumar");
    }

    @Test
    void byName_whenTheCellDiffersOnlyInCaseAndSpacing_isThatHolder() {
        // When / Then
        assertThat(accountHolders.byName(EMAIL, "  ravi   KUMAR ", "Trade 3")).isSameAs(ravi);
        assertThat(accountHolders.byName(EMAIL, "self", "Trade 3")).isSameAs(own);
    }

    @Test
    void byName_whenTheCellIsBlank_isTheLoginsOwn() {
        // When / Then
        assertThat(accountHolders.byName(EMAIL, " ", "Trade 3")).isSameAs(own);
        assertThat(accountHolders.byName(EMAIL, null, "Trade 3")).isSameAs(own);
    }

    @Test
    void byName_whenNoHolderHasTheName_refusesNamingTheRowNotTheName() {
        // When / Then — a typo is refused rather than starting a holding of its own
        assertThatThrownBy(() -> accountHolders.byName(EMAIL, "Ravi Kumarr", "Trade 3"))
                .isInstanceOf(BadRequestException.class).hasMessage("Trade 3 " + AccountHolders.NOT_REGISTERED)
                .hasMessageNotContaining("Kumarr");
    }

    @Test
    void register_whenTheNameIsTakenInAnotherCaseOrSpacing_refuses() {
        // When / Then
        assertThatThrownBy(() -> accountHolders.register(EMAIL, " RAVI  kumar")).isInstanceOf(BadRequestException.class)
                .hasMessage(AccountHolders.TAKEN).extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.NAME_TAKEN));
        verify(repository, never()).save(any());
    }

    @Test
    void register_whenTheNameIsFree_storesItTrimmed() {
        // When
        AccountHolderEntity asha = accountHolders.register(EMAIL, "  Asha ");

        // Then
        assertThat(asha.getName()).isEqualTo("Asha");
        assertThat(asha.getEmail()).isEqualTo(EMAIL);
        assertThat(asha.isOwn()).isFalse();
    }

    @Test
    void rename_whenOnlyTheCaseChanges_renamesTheHolderAloneUnderTheSameId() {
        // When
        accountHolders.rename(EMAIL, "ravi-id", "RAVI KUMAR");

        // Then
        assertThat(ravi.getName()).isEqualTo("RAVI KUMAR");
        verify(events, never()).publishEvent(any());
    }

    @Test
    void names_whenHoldersAreAskedForByIdSomeTwice_answersEachNameByItsId() {
        // Given
        when(repository.findAllById(Set.of("own-id", "ravi-id"))).thenReturn(List.of(own, ravi));

        // When
        Map<String, String> names = accountHolders.names(List.of("ravi-id", "own-id", "ravi-id"));

        // Then
        assertThat(names).containsExactlyInAnyOrderEntriesOf(Map.of("own-id", "Self", "ravi-id", "Ravi Kumar"));
    }

    @Test
    void rename_whenAnotherHolderHasTheName_refuses() {
        // When / Then
        assertThatThrownBy(() -> accountHolders.rename(EMAIL, "ravi-id", "self")).isInstanceOf(BadRequestException.class)
                .hasMessage(AccountHolders.TAKEN).extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.NAME_TAKEN));
        verify(events, never()).publishEvent(any());
    }

    @Test
    void merge_whenTwoHoldersAreOne_movesTheRowsAndRemovesTheMergedHolder() {
        // When
        AccountHolderEntity into = accountHolders.merge(EMAIL, "ravi-id", "own-id");

        // Then
        assertThat(into).isSameAs(own);
        verify(events).publishEvent(new AccountHolderMoved(EMAIL, "ravi-id", "own-id"));
        verify(repository).delete(ravi);
    }

    @Test
    void merge_whenTheLoginsOwnHolderIsMerged_refuses() {
        // When / Then
        assertThatThrownBy(() -> accountHolders.merge(EMAIL, "own-id", "ravi-id")).isInstanceOf(BadRequestException.class)
                .hasMessage(AccountHolders.OWN_MERGED).extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.OWN_ENTRY));
        verify(repository, never()).delete(any());
    }

    @Test
    void merge_whenAHolderIsMergedIntoItself_refuses() {
        // When / Then
        assertThatThrownBy(() -> accountHolders.merge(EMAIL, "ravi-id", "ravi-id")).isInstanceOf(BadRequestException.class)
                .hasMessage(AccountHolders.SELF_MERGED).extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.SAME_PERSON));
        verify(events, never()).publishEvent(any());
    }
}
