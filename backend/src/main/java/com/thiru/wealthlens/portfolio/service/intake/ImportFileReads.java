package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Shares reference reads across the independent transactions of one broker file. */
@Component
@RequiredArgsConstructor
public class ImportFileReads {

    private final CorporateActionRepository corporateActionRepository;
    private final ThreadLocal<FileReads> current = new ThreadLocal<>();

    public <T> T during(Supplier<T> importFile) {
        if (current.get() != null) {
            throw new IllegalStateException("A broker import is already running on this thread");
        }
        current.set(new FileReads(new HashMap<>(), new HashMap<>()));
        try {
            return importFile.get();
        } finally {
            current.remove();
        }
    }

    public List<CorporateActionEntity> actions(String stockCode, List<CorporateActionType> types) {
        FileReads reads = current.get();
        if (reads == null) {
            return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, types);
        }
        ActionKey key = new ActionKey(stockCode, List.copyOf(types));
        return reads.actions().computeIfAbsent(key, lookup ->
                corporateActionRepository.findByStockCodeAndTypeIn(lookup.stockCode(), lookup.types()));
    }

    public AccountHolderEntity holder(String email, String holderId, Supplier<AccountHolderEntity> resolve) {
        FileReads reads = current.get();
        return reads == null ? resolve.get() : reads.holders().computeIfAbsent(new HolderKey(email, holderId), key -> resolve.get());
    }

    private record FileReads(Map<ActionKey, List<CorporateActionEntity>> actions, Map<HolderKey, AccountHolderEntity> holders) {
    }

    private record ActionKey(String stockCode, List<CorporateActionType> types) {
    }

    private record HolderKey(String email, String holderId) {
    }
}
