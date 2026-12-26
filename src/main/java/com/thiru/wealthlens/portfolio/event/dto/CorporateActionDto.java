package com.thiru.wealthlens.portfolio.event.dto;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import lombok.Data;

@Data
public class CorporateActionDto {
    private String id;
    private String stockCode;
    private String stockName;
    private String toStockCode;
    private String toStockName;
    private String toIsin;
    /** What the action is; every perform and every record of one turns on it (W-358d4). */
    @NotNull
    private CorporateActionType type;
    private AssetType assetType = AssetType.EQUITY;
    private String description;
    private String actionPrice;
    private String ratio;
    private int priority;
    private DemergerDetailDto demergerDetail;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate exDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate recordDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_FORMAT)
    private LocalDate allotmentDate;

    private LocalDate announcementDate;
    private LocalDate windowOpens;
    private LocalDate windowCloses;
    private LocalDate windowSettles;
    private List<CorporateActionLegDto> legs;

    @JsonIgnore
    public CorporateActionEntity getAsEntity() {
        CorporateActionEntity corporateAction = new CorporateActionEntity();

        corporateAction.setStockCode(stockCode);
        corporateAction.setStockName(stockName);
        corporateAction.setToStockCode(toStockCode);
        corporateAction.setToStockName(toStockName);
        corporateAction.setToIsin(toIsin);
        corporateAction.setType(type);
        corporateAction.setAssetType(assetType);
        corporateAction.setDescription(description);
        corporateAction.setActionPrice(actionPrice);
        corporateAction.setRatio(ratio);
        corporateAction.setExDate(exDate);
        corporateAction.setRecordDate(recordDate);
        corporateAction.setAllotmentDate(allotmentDate);
        corporateAction.setAnnouncementDate(announcementDate);
        corporateAction.setWindowOpens(windowOpens);
        corporateAction.setWindowCloses(windowCloses);
        corporateAction.setWindowSettles(windowSettles);
        corporateAction.setPriority(priority);
        corporateAction.setDemergerDetail(toDemergerDetail());

        return corporateAction;
    }

    private DemergerDetail toDemergerDetail() {
        if (demergerDetail == null) {
            return null;
        }
        var demergerStocks = demergerDetail.demergerStocks().stream().map(CorporateActionDto::toDemergerStock).toList();

        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio(demergerDetail.demergerRatio());
        detail.setDemergerPriceRatio(demergerDetail.demergerPriceRatio());
        detail.setMainStockCode(demergerDetail.mainStockCode());
        detail.setMainStockName(demergerDetail.mainStockName());
        detail.setDemergerStocks(demergerStocks);
        return detail;
    }

    private static DemergerDetail.DemergerStock toDemergerStock(CorporateActionDto.DemergerStockDto demergerStockDto) {
        var demergerStock = new DemergerDetail.DemergerStock();
        demergerStock.setStockCode(demergerStockDto.stockCode());
        demergerStock.setStockName(demergerStockDto.stockName());
        demergerStock.setIsin(demergerStockDto.isin());
        return demergerStock;
    }

    public record DemergerDetailDto(
            String demergerRatio,
            String demergerPriceRatio,
            String mainStockCode,
            String mainStockName,
            List<DemergerStockDto> demergerStocks
    ) {
    }

    /** @param instrumentKind what the allotted stock is; needed with its ISIN where the stock is not on file yet, which keeps it (W-783) */
    public record DemergerStockDto(String stockCode, String stockName, String isin, InstrumentKind instrumentKind) {
        public DemergerStockDto(String stockCode, String stockName) {
            this(stockCode, stockName, null, null);
        }
    }
}
