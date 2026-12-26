package com.thiru.wealthlens.portfolio.holding.dto;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.profitloss.dto.charges.AssetCharges;
import com.thiru.wealthlens.portfolio.profitloss.dto.charges.ChargeNote;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
@Getter
@Setter
@NoArgsConstructor
@ToString
public class AssetResponse {
	private String email;
	private String stockCode;
	private String stockName;
	private String exchangeName;
	private BrokerName brokerName;
	private AssetType assetType;
	private InstrumentKind instrumentKind;
	private LocalDate maturityDate;
	private Double price;
	private Double quantity;
	private Double totalQuantity;
	private Double totalValue;
	private TransactionType transactionType;
	private String orderId;
	private List<OrderTimeQuantity> orderTimeQuantities = new ArrayList<>();
	private String timezoneId = TLocalDate.TIME_ZONE_IST;
	private String accountHolder;
	private String accountHolderId;
	private String remarks;
	private double brokerCharges;
	private double miscCharges;
	private String comment;
	private CorporateActionType corporateActionType;
	private List<String> buyTransactionIds = new ArrayList<>();
	private List<String> sellTransactionIds = new ArrayList<>();
	/** The entry each held lot came from, a trade or not: what {@link #buyTransactionIds} names, with its kind (W-540q11). */
	private List<HoldingAcquisition> acquisitions = new ArrayList<>();
	List<CorporateActionDto> corporateActions = new ArrayList<>();

	@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
	private LocalDate transactionDate;

	private Map<String, Double> transactionQuantities;

	/**
	 * Days from each buy date in {@link #transactionQuantities} to today — a fact of the holding; any term it gives is
	 * the tax side's to decide (W-160e, D-362).
	 */
	private Map<String, Long> daysHeld;

	/** What the held lots' cost and acquisition dates rest on, ordered by date, evidence and bound (W-598, D-1486). */
	private List<LotEvidence> lotEvidence = new ArrayList<>();

	/** The first and last day this stock was traded at this broker for this holder, sales included; null on a single lot, and on a holding never traded (W-661). */
	private LocalDate firstTradedOn;
	private LocalDate lastTradedOn;

	private TradeSegment segment;
	/** This lot's share of its buy's charges, as stored on the lot (W-358c2: kept from the stored shape, C1a). */
	private double allocatedBuyCharges;
	private double allocatedBuyMiscCharges;

	/**
	 * What this holding has cost in charges, on the way in and on the way out.
	 *
	 * <p>Null when nothing was ever priced against it. Where the view groups several lots into one
	 * row, the buy side is merged by code rather than presented as a contract note — see
	 * {@link ChargeNote}.
	 */
	private AssetCharges charges;
}
