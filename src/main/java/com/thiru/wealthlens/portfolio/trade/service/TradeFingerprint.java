package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;

import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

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

    /** The words a key held for a trade's account type before W-505b, in the place it held them (C2a: an earlier file is still known). */
    private static final List<String> TYPES_BEFORE_W505B = List.of("SELF", "OUTSOURCED");

    /** The holder is its register id (W-505b C3), so a rename never makes a retry look new. */
    public static String of(String email, AssetRequest request) {
        String material = String.join(String.valueOf(SEPARATOR),
                String.valueOf(email),
                String.valueOf(request.getStockCode()),
                String.valueOf(request.getBrokerName()),
                String.valueOf(request.getAccountHolderId()),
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
     * An upload or import row's trade, for its idempotency key (W-440a): {@link #of}'s fields and the venue, segment and order the
     * row also names, so two rows a broker's export tells apart are never one. Quantity and price are written as plain decimals, so
     * the key reads as the amount at every size ({@code String.valueOf} writes {@code 1.0E7}). Not unique on its own — two equal
     * rows are two trades — so the caller adds the row's occurrence among equal rows of its file.
     *
     * @param holder what names the holder and never changes for the row: an upload's cell as written (a key stored before the
     *               register, W-502a, is still the key of the same row sent again), an import's register id (W-506)
     */
    public static String ofRow(String email, AssetRequest request, String holder) {
        return sha256(rowMaterial(email, request, List.of(String.valueOf(holder))));
    }

    /**
     * The keys {@link #ofRow} made before W-505b (C2a), when the material also held the account type after the holder, and an
     * import named its holder by its register name: one per type, so a row stored then is still recognised when its file comes back.
     */
    public static List<String> ofRowBeforeW505b(String email, AssetRequest request, String holderAsNamed) {
        return TYPES_BEFORE_W505B.stream().map(type -> sha256(rowMaterial(email, request, List.of(String.valueOf(holderAsNamed), type))))
                .toList();
    }

    private static String rowMaterial(String email, AssetRequest request, List<String> holderFields) {
        return String.join(String.valueOf(SEPARATOR),
                String.valueOf(email),
                String.valueOf(request.getBrokerName()),
                String.join(String.valueOf(SEPARATOR), holderFields),
                String.valueOf(request.getAssetType()),
                String.valueOf(request.getSegment()),
                String.valueOf(request.getExchangeName()),
                String.valueOf(request.getStockCode()),
                String.valueOf(request.getTransactionType()),
                String.valueOf(request.getTransactionDate()),
                plain(request.getQuantity()),
                plain(request.getPrice()),
                String.valueOf(request.getOrderId()));
    }

    private static String plain(Double amount) {
        return amount == null ? "null" : BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
    }

    /** The hex SHA-256 of {@code material}; shared with {@link CapitalGainsSummaryService}'s computation reference. */
    public static String sha256(String material) {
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
