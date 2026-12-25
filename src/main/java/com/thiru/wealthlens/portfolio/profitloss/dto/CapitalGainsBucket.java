package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.Acquisition;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.profitloss.dto.enums.SttEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.dto.TradeVenue;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.modulith.NamedInterface;

/**
 * One year's disposals for one set of facts about one kind of asset, as {@code portfolio} publishes them
 * ({@code 13-edge-cases.md} R-10; D-237).
 *
 * <p>Amounts, never a gain or a tax: {@code portfolio} owns which disposals happened and what they made, the tax side owns
 * the rate. So the bucket carries what the rate depends on — the asset and, for a fund, its holdings shares, since listed
 * equity and equity-oriented funds are charged apart from everything else (W-437a) — and what the records say of securities transaction tax
 * on the buy and on the sale, paid, not paid or unknown, which the special rates are conditioned on (S2 ss.196, 198;
 * D-241, D-292), and where and how each side was traded, which decides whether STT was chargeable where no record
 * says (D-295); and how and when the
 * lots were acquired, the facts any waiver of that condition turns on (S.O. 5054(E); W-088f, D-249) — facts only, so a
 * change in the law is a change in the tax side's rule data, never here; no rate basis of its own. No term and no
 * head of income either: whether the capital-gains head takes a bucket, and whether it is short-term or long-term, the
 * tax side decides from these facts (W-160a, D-363; W-160b); and which charges reduce the gain, so the gain itself, is
 * the tax side's too (W-162a, D-375).
 *
 * @param assetType what was disposed of
 * @param fundShares a mutual fund's or exchange-traded fund's holdings shares for the sale's tax year (W-437a, D-1073; W-650h); empty for any other asset
 * @param bondFacts a bond or debenture's registered facts (W-437c, D-1088); empty for any other asset
 * @param instrumentKind which of the instruments traded as a share it is, such as an exchange-traded fund or a REIT (W-600, W-650h); empty
 *         while its kind is not on file, and for any other asset
 * @param sttOnAcquisition what the records say of securities transaction tax on the buys these gains came from
 * @param sttOnTransfer what they say of it on the sales
 * @param acquisitionVenue where and how the buys were traded, as recorded
 * @param transferVenue where and how the sales were traded, as recorded
 * @param acquisition how the lots these gains came from were acquired; {@code UNRECORDED} where no row says
 * @param acquiredOn the date those lots were acquired
 * @param transferredOn the date the disposals in this bucket were made — with {@code acquiredOn}, what the holding
 *         period is counted from and to on the tax side (W-088k2, D-304)
 * @param maturesOn the lots' maturity date as their buys recorded it, such as a sovereign gold bond's (W-437b, D-1086); empty
 *         for an asset with none and for disposals recorded before V19
 * @param stampDutyValueRupees a land or building sale's stamp duty value as entered (W-088g6); empty for any other asset and
 *         for a sale stored before V27
 * @param agreement a land or building sale's earlier agreement as entered (W-088g6b); empty for any other asset, for a
 *         sale entered without one and for a sale stored before V30
 * @param improvements a land or building sale's improvements as entered (W-088g7); empty for any other asset and for a
 *         sale stored before V28
 * @param valuation a land or building sale's fair market value as entered (W-088g8); empty for any other asset, for a sale
 *         entered without one and for a sale stored before V29
 * @param previousOwner the previous owner of a land or building its seller received by gift, will or inheritance, as entered
 *         (W-226); empty for any other asset, for a purchase and for a sale stored before V31
 * @param taxedOnReceiptRupees a land or building sale's amount taxed as its seller's income when they received it, as
 *         entered (W-453b); empty for any other asset, for a sale entered without one and for a sale stored before V32
 * @param saleId the disposal row when a comparison uses that sale alone (W-088g6, W-586d); empty for grouped disposals
 * @param disposalCorporateAction the action recorded on the disposal, if any
 * @param amounts what the disposals fetched, cost and were charged on each side
 * @param acquiredOnBound whether {@code acquiredOn} is exact or an upper bound ({@code ON_OR_BEFORE})
 */
@NamedInterface(name = "gains", propagate = false)
public record CapitalGainsBucket(
        AssetType assetType,
        Optional<FundShares> fundShares,
        Optional<BondFacts> bondFacts,
        Optional<InstrumentKind> instrumentKind,
        Optional<PropertyKind> propertyKind,
        SttEvidence sttOnAcquisition,
        SttEvidence sttOnTransfer,
        TradeVenue acquisitionVenue,
        TradeVenue transferVenue,
        Acquisition acquisition,
        LocalDate acquiredOn,
        LocalDate transferredOn,
        Optional<LocalDate> maturesOn,
        Optional<Double> stampDutyValueRupees,
        Optional<PropertyAgreement> agreement,
        List<PropertyImprovement> improvements,
        Optional<PropertyValuation> valuation,
        Optional<PropertyPreviousOwner> previousOwner,
        Optional<Double> taxedOnReceiptRupees,
        Optional<String> saleId,
        CapitalGainsAmounts amounts,
        Optional<CorporateActionType> disposalCorporateAction,
        AcquisitionDateBound acquiredOnBound,
        PreviousOwnerAcquisition previousOwnerAcquisition) {

    public CapitalGainsBucket {
        if (Stream.of(assetType, fundShares, bondFacts, instrumentKind, propertyKind, sttOnAcquisition, sttOnTransfer, acquisitionVenue,
                transferVenue, acquisition, acquiredOn, transferredOn, maturesOn, stampDutyValueRupees, agreement, improvements,
                valuation, previousOwner, taxedOnReceiptRupees, saleId, amounts, disposalCorporateAction, acquiredOnBound,
                previousOwnerAcquisition)
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("A capital-gains bucket needs its asset type, STT"
                    + " evidence, venues, acquisition, acquisition date, transfer date and amounts; pass Optional.empty() for an asset"
                    + " with no fund shares, bond facts, instrument kind or property kind, UNKNOWN for STT with no record, TradeVenue.UNRECORDED for no venue and"
                    + " Optional.empty() for no maturity, no stamp duty value, no agreement, no valuation, no previous owner, no amount taxed on receipt or no sale of its own, and an empty list for no improvements");
        }
        improvements = List.copyOf(improvements);
    }
}
