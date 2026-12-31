package com.thiru.wealthlens.tax.planning.workspace;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FairMarketValueBasis;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.workspace.DraftEntryRefusal.Reason;
import java.util.List;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.KeyDeserializer;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.ObjectNode;

/**
 * A draft's inputs as text and as {@link DraftInputs}. Strict, so a misspelt field is refused rather than dropped. A
 * refusal names where, never the value, which may be an amount or an identifier ({@code DR 14} O1.1).
 */
final class DraftInputsMapper {

    static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .addMixIn(FairMarketValueBasis.class, FairMarketValueBasisJson.class)
            .addMixIn(Declaration.class, DeclarationJson.class)
            .addModule(new SimpleModule()
                    .addKeyDeserializer(ComponentCode.class, new KeyDeserializer() {
                        @Override
                        public Object deserializeKey(String key, DeserializationContext context) {
                            return new ComponentCode(key);
                        }
                    })
                    .addKeyDeserializer(DeclarationCode.class, new KeyDeserializer() {
                        @Override
                        public Object deserializeKey(String key, DeserializationContext context) {
                            return new DeclarationCode(key);
                        }
                    })
                    .addKeyDeserializer(RegimeCode.class, new KeyDeserializer() {
                        @Override
                        public Object deserializeKey(String key, DeserializationContext context) {
                            return new RegimeCode(key);
                        }
                    })
                    .addKeyDeserializer(TaxYearId.class, new KeyDeserializer() {
                        @Override
                        public Object deserializeKey(String key, DeserializationContext context) {
                            return TaxYearId.of(Integer.parseInt(key));
                        }
                    }))
            .build();

    /** Writes the engine's facts as the text {@link #MAPPER} reads: a record's own parts, never what it works out from them. */
    private static final JsonMapper FACTS = MAPPER.rebuild()
            .changeDefaultVisibility(checker -> checker.withFieldVisibility(JsonAutoDetect.Visibility.ANY)
                    .withGetterVisibility(JsonAutoDetect.Visibility.NONE).withIsGetterVisibility(JsonAutoDetect.Visibility.NONE))
            .addModule(new SimpleModule("facts").addKeySerializer(ComponentCode.class, new ValueSerializer<>() {
                @Override
                public void serialize(ComponentCode code, JsonGenerator generator, SerializationContext context) {
                    generator.writeName(code.value());
                }
            }))
            .build();

    private DraftInputsMapper() {
    }

    /** The engine's sealed type, named in JSON from here because {@code tax.engine} holds no JSON of its own inputs. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME)
    @JsonSubTypes({
        @JsonSubTypes.Type(FairMarketValueBasis.ListedTraded.class),
        @JsonSubTypes.Type(FairMarketValueBasis.ListedNotTraded.class),
        @JsonSubTypes.Type(FairMarketValueBasis.MerchantBankerValue.class)
    })
    private interface FairMarketValueBasisJson {
    }

    /** A person's answer to a question of the year (W-090a2), named in JSON as {@link FairMarketValueBasisJson} is. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME)
    @JsonSubTypes({@JsonSubTypes.Type(Declaration.YesNo.class), @JsonSubTypes.Type(Declaration.Amount.class)})
    private interface DeclarationJson {
    }

    static String blank() {
        return MAPPER.writeValueAsString(DraftInputs.blank());
    }

    static JsonNode tree(String json) {
        return DraftEntryIds.named(withPartsAddedSince(MAPPER.readTree(json)));
    }

    /** A document holding {@code entered} alone, its entries named by {@code ids} (W-966). */
    static JsonNode tree(EnteredFacts entered, DraftEntryIds.EntryIds ids) {
        DraftInputs blank = DraftInputs.blank();
        return DraftEntryIds.named(FACTS.valueToTree(new DraftInputs(entered, blank.filing(), blank.brought(), blank.thirdParties(),
                blank.evidence(), blank.onboarding(), blank.employerYears())), ids);
    }

    static String text(JsonNode tree) {
        return MAPPER.writeValueAsString(tree);
    }

    /** The stored document, which {@link #requireBinds} already checked. */
    static DraftInputs read(String json) {
        return bind(tree(json));
    }

    /** The stored document with its family links named by id; {@code family} the profile's member ids in the order added (W-503). */
    static JsonNode tree(String json, List<String> family) {
        return FamilyLinks.named(tree(json), family);
    }

    /** As {@link #read(String)}, its family links named by id (W-503). */
    static DraftInputs read(String json, List<String> family) {
        return bind(tree(json, family));
    }

    /** Binds {@code tree}, the entry ids W-504a/W-504b store turned into what the engine's own records name. */
    static DraftInputs bind(JsonNode tree) {
        return MAPPER.treeToValue(DraftEntryIds.forEngine(tree), DraftInputs.class);
    }

    /**
     * A draft stored before W-089a has no {@code additionalSalaryShares}, one stored before W-089a1 no
     * {@code lumpSumReceipts}, and one stored before W-088i3 no {@code houseReinvestmentChargeBacks}; one stored before W-620
     * has no {@code speculationLossCarriedForward} in {@code brought}, and one stored before W-460 no
     * {@code providentFundPayouts}; one stored before W-082e has no {@code regimeOptionsExercised} in {@code brought}; one stored
     * before W-622a has no {@code derivativeResults}, and no {@code businessLossCarriedForward} in {@code brought}. The engine's records refuse a missing part. It held none,
     * so it reads as holding none, and a patch can add the first entry to it.
     */
    private static JsonNode withPartsAddedSince(JsonNode stored) {
        if (stored.get("entered") instanceof ObjectNode entered) {
            for (String list : List.of("additionalSalaryShares", "lumpSumReceipts", "houseReinvestmentChargeBacks",
                    "providentFundPayouts", "derivativeResults", "incomeOfOthers")) {
                if (!entered.has(list)) {
                    entered.putArray(list);
                }
            }
        }
        if (stored.get("brought") instanceof ObjectNode brought) {
            for (String map : List.of("speculationLossCarriedForward", "businessLossCarriedForward", "regimeOptionsExercised")) {
                if (!brought.has(map)) {
                    brought.putObject(map);
                }
            }
        }
        return stored;
    }

    /** Refuses {@code tree} unless it binds to {@link DraftInputs}, so nothing the engine cannot read is stored. */
    static DraftInputs requireBinds(JsonNode tree) {
        try {
            return bind(tree);
        } catch (JacksonException e) {
            String at = "/" + e.getPath().stream()
                    .map(reference -> reference.getPropertyName() != null ? reference.getPropertyName()
                            : String.valueOf(reference.getIndex()))
                    .collect(Collectors.joining("/"));
            throw new ExplainedRefusalException("The draft's inputs do not fit at " + at, whyNot(e, at));
        }
    }

    /** A check with a reason of its own names its field from the entry it checks, whose path only the binding knows. */
    private static DraftEntryRefusal whyNot(JacksonException e, String at) {
        if (e.getCause() instanceof ExplainedRefusalException explained && explained.getFacts() instanceof DraftEntryRefusal own) {
            return DraftEntryRefusal.at(own.reason(), at + own.at());
        }
        return DraftEntryRefusal.at(switch (e) {
            case UnrecognizedPropertyException _ -> Reason.FIELD_NOT_KNOWN;
            case MismatchedInputException _ -> Reason.VALUE_NOT_READ;
            default -> Reason.ENTRY_BREAKS_A_RULE;
        }, at);
    }
}
