package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A stable hash of the fields that make a trade the trade it is.
 *
 * <p>The fallback when a client supplies no idempotency key. Two submissions of the same trade
 * produce the same fingerprint, which is what makes a retry detectable — and also why the
 * fingerprint alone can never be a unique constraint: two genuinely identical trades on one day are
 * legitimate and must both be accepted. It is the fingerprint <em>plus a short time window</em>
 * that distinguishes a retry from a real second trade.
 */
public final class TradeFingerprint {

    private TradeFingerprint() {
    }

    /** Separates fields so "AB" + "C" cannot digest the same as "A" + "BC". */
    private static final char SEPARATOR = '\u001f';

    public static String of(String email, AssetRequest request) {
        String material = String.join(String.valueOf(SEPARATOR),
                String.valueOf(email),
                String.valueOf(request.getStockCode()),
                String.valueOf(request.getBrokerName()),
                String.valueOf(request.getAccountHolder()),
                String.valueOf(request.getAccountType()),
                String.valueOf(request.getAssetType()),
                String.valueOf(request.getSegment()),
                String.valueOf(request.getExchangeName()),
                String.valueOf(request.getTransactionType()),
                String.valueOf(request.getQuantity()),
                String.valueOf(request.getPrice()),
                String.valueOf(request.getTransactionDate()));
        return sha256(material);
    }

    /**
     * An upload row's trade, for its idempotency key (W-440a): {@link #of}'s fields and the venue, segment, account
     * type and order the row also names, so two rows a broker's export tells apart are never one. Quantity and price
     * are written as plain decimals, so the key reads as the amount at every size ({@code String.valueOf} writes
     * {@code 1.0E7}). Not unique on its own — two equal rows are two trades — so the caller adds the row's occurrence
     * among equal rows of its file. The holder is as the file or request wrote it, not its register id, so a key stored before
     * the register (W-502a) is still the key of the same row sent again.
     */
    public static String ofRow(String email, AssetRequest request, String holderAsWritten) {
        String material = String.join(String.valueOf(SEPARATOR),
                String.valueOf(email),
                String.valueOf(request.getBrokerName()),
                String.valueOf(holderAsWritten),
                String.valueOf(request.getAccountType()),
                String.valueOf(request.getAssetType()),
                String.valueOf(request.getSegment()),
                String.valueOf(request.getExchangeName()),
                String.valueOf(request.getStockCode()),
                String.valueOf(request.getTransactionType()),
                String.valueOf(request.getTransactionDate()),
                plain(request.getQuantity()),
                plain(request.getPrice()),
                String.valueOf(request.getOrderId()));
        return sha256(material);
    }

    private static String plain(Double amount) {
        return amount == null ? "null" : BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }

    /** The hex SHA-256 of {@code material}; shared with {@link CapitalGainsSummaryService}'s computation reference. */
    static String sha256(String material) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is required of every JVM, so this cannot happen -- but swallowing it would
            // silently disable duplicate detection, which is worse than failing the trade.
            throw new IllegalStateException("SHA-256 is unavailable, so trades cannot be fingerprinted", e);
        }
    }
}
