package com.thiru.wealthlens.portfolio.trade.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.entity.helper.AuditColumns;
import com.thiru.wealthlens.shared.entity.query.SearchableField;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(schema = "portfolio", name = "transactions")
@EntityListeners(AuditingEntityListener.class)
@AllArgsConstructor
@NoArgsConstructor
@Data
public class TransactionEntity {

	@JsonIgnore
	@Id
	private String id;

	@Column(name = "email", nullable = false)
	private String email;

	@Column(name = "stock_code")
	private String stockCode;

	@Column(name = "stock_name")
	private String stockName;

	/** The ISIN as traded, the registry's for the code on the trade day (W-522); none for an FD or a policy, and on rows before W-522. */
	@Column(name = "isin")
	private String isin;

	@Column(name = "exchange_name")
	private String exchangeName;

	@Column(name = "broker_name")
	@Enumerated(EnumType.STRING)
	private BrokerName brokerName;

	@Column(name = "price")
	private double price;

	@Column(name = "quantity")
	private Double quantity;

	@Column(name = "total_value")
	private double totalValue;

	/** Delivery for everything recorded before Chunk 10b; there was no segment concept until then. */
	@Column(name = "segment")
	@Enumerated(EnumType.STRING)
	private TradeSegment segment = TradeSegment.DELIVERY;

	@Column(name = "broker_charges")
	private double brokerCharges;

	@Column(name = "misc_charges")
	private double miscCharges;

	@Column(name = "comment")
	private String comment;

	@Column(name = "asset_type")
	@Enumerated(EnumType.STRING)
	private AssetType assetType;

	@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
	@Column(name = "maturity_date")
	private LocalDate maturityDate;

	@Column(name = "order_id")
	private String orderId;

	@Column(name = "order_execution_time")
	private LocalDateTime orderExecutionTime;

	@Column(name = "timezone_id")
	private String timezoneId = TLocalDate.TIME_ZONE_IST;

	/** The holder's id in {@code portfolio.account_holders}, the one place its name is kept (W-502a, W-502b). */
	@Column(name = "account_holder_id", nullable = false)
	private String accountHolderId;

	@Column(name = "transaction_type")
	@Enumerated(EnumType.STRING)
	private TransactionType transactionType;

	@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
	@Column(name = "transaction_date")
	private LocalDate transactionDate;

	@Column(name = "corporate_action")
	@Enumerated(EnumType.STRING)
	private CorporateActionType corporateActionType;

	@Column(name = "corporate_actions_json")
	@Convert(converter = CorporateActionListConverter.class)
	List<CorporateActionEntity> corporateActions = new ArrayList<>();

	/**
	 * The client's own idempotency key, when it supplies one — authoritative, and permanent.
	 *
	 * <p>Unique and sparse: a key may be absent, but a key that is present identifies exactly one
	 * transaction forever. Unlike {@link #tradeFingerprint} this carries no time window, because the
	 * client has asserted that two submissions bearing this key are the same submission.
	 */
	@Column(name = "idempotency_key")
	private String idempotencyKey;

	/**
	 * The derived fallback when no client key is supplied — a hash of the trade's identifying fields.
	 *
	 * <p><b>Deliberately not unique.</b> Two genuinely identical trades on one day are legitimate and
	 * must both be accepted, so a fingerprint on its own can never reject anything. It is the
	 * fingerprint <em>within a short window of</em> {@link #submittedAt} that marks a retry.
	 */
	@Column(name = "trade_fingerprint")
	private String tradeFingerprint;

	/**
	 * When the trade was submitted, as distinct from the date it was dated.
	 *
	 * <p>Stored explicitly rather than read from {@code auditMetadata.createdAt}: this class carries
	 * {@code @AllArgsConstructor}; Hibernate never uses it to materialise a row (it always uses the
	 * no-arg constructor and property access), but a window that anchored on audit metadata would
	 * still be wrong the moment anything else constructs this entity directly.
	 */
	@Column(name = "submitted_at")
	private LocalDateTime submittedAt;

	@Column(name = "source_temp_transaction_id")
	private String sourceTempTransactionId;

	/** The lot whose holding earned this demerger allotment (W-540e2b); null for a trade and for a bonus credit. */
	@Column(name = "source_lot_id")
	private String sourceLotId;

	/** Whether the trade is delivery or intraday (W-540j); null means it was stored before W-540j and is read as delivery. */
	@Column(name = "trade_nature")
	@Enumerated(EnumType.STRING)
	private TradeNature tradeNature;

	/** The broker's own product text as given (W-540g G3, W-540j); null when the route names none. */
	@Column(name = "product")
	private String product;

	/** When the trade was voided (W-540k); null means live. A voided trade is not replayed, held or sold. */
	@Column(name = "voided_at")
	private LocalDateTime voidedAt;

	@Column(name = "status")
	@Enumerated(EnumType.STRING)
	private TransactionStatus status;

	@Column(name = "asset_request_json")
	@Convert(converter = AssetRequestConverter.class)
	private AssetRequest assetRequest;

	/**
	 * The flow that received the trade: on a {@code TEMPORARY} one so its redrive uses the same flow (W-270), and on
	 * every stored trade so the lot shape it was given can be told — V1 merges a same-day buy, V2 does not — when
	 * {@code assets} is rebuilt (W-283a1, D-580). Absent on a bonus allotment, which no flow received, and on a
	 * transaction stored before W-283a1 (a temporary before W-270 is redriven through V1, D-555 C2a).
	 */
	@Column(name = "trade_flow")
	@Enumerated(EnumType.STRING)
	private TradeFlow tradeFlow;

	@Embedded
	@Setter(value = AccessLevel.NONE)
	private AuditColumns auditMetadata = new AuditColumns();

	/** What a search may filter on; the owner's email is never one, it comes from the token (W-663). */
	public static final Map<String, SearchableField> SEARCHABLE_FIELDS = Map.of(
			"transaction_date", SearchableField.date("transactionDate"),
			"transaction_type", SearchableField.constant("transactionType", TransactionType.class),
			"account_holder_id", SearchableField.text("accountHolderId"),
			"exchange_name", SearchableField.text("exchangeName"),
			"stock_code", SearchableField.text("stockCode"),
			"stock_name", SearchableField.text("stockName"),
			"broker_name", SearchableField.constant("brokerName", BrokerName.class),
			"asset_type", SearchableField.constant("assetType", AssetType.class));

	@PrePersist
	void assignIdIfAbsent() {
		if (this.id == null) {
			this.id = UUID.randomUUID().toString();
		}
	}
}
