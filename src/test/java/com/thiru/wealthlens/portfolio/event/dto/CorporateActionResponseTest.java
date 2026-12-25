package com.thiru.wealthlens.portfolio.event.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CorporateActionResponseTest {

    @Test
    void from_whenADemergerIsAnswered_carriesItsDetailWithoutAnEmptyFlag() {
        // Given — m1.6.1 answered a demerger's detail as its fields alone (W-419, D-1002); W-523 adds toIsin and demergerStock.isin
        DemergerDetail.DemergerStock child = new DemergerDetail.DemergerStock();
        child.setStockCode("JIOFIN");
        child.setStockName("Jio Financial");
        child.setIsin("INE000D01011");
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:1");
        detail.setMainStockCode("RELIANCE");
        detail.setDemergerStocks(List.of(child));
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("RELIANCE");
        action.setToIsin("INE000A01029");
        action.setType(CorporateActionType.DEMERGER);
        action.setDemergerDetail(detail);

        // When
        JsonNode root = JsonMapper.builder().build().valueToTree(CorporateActionResponse.from(action));
        JsonNode answered = root.get("demergerDetail");

        // Then
        assertThat(root.get("toIsin").asString()).isEqualTo("INE000A01029");
        assertThat(answered.get("mainStockCode").asString()).isEqualTo("RELIANCE");
        assertThat(answered.get("demergerStocks").get(0).get("isin").asString()).isEqualTo("INE000D01011");
        assertThat(answered.has("empty")).isFalse();
    }
}
