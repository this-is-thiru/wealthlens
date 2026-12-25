package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;

/** One account holder of the login: the id requests name it by, its name, and whether it is the login's own account (W-502a). */
public record AccountHolderResponse(String id, String name, boolean own) {

    public static AccountHolderResponse from(AccountHolderEntity holder) {
        return new AccountHolderResponse(holder.getId(), holder.getName(), holder.isOwn());
    }
}
