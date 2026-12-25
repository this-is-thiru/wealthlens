package com.thiru.wealthlens.shared.dto;

import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;

public interface TransactionEntityProtoType {
    TransactionEntity asTransaction();
}
