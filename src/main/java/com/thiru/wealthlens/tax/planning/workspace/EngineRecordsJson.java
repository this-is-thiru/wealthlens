package com.thiru.wealthlens.tax.planning.workspace;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.thiru.wealthlens.tax.engine.input.Assessee;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Huf;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/** The engine's records as text that reads back equal, so a plan can be worked out again from what it was made of (W-945). */
public final class EngineRecordsJson {

    /** A record's own parts alone: what it works out from them, such as {@code Money.isWholeRupees}, is no part of it. */
    private static final JsonMapper MAPPER = DraftInputsMapper.MAPPER.rebuild()
            .changeDefaultVisibility(visible -> visible.withIsGetterVisibility(JsonAutoDetect.Visibility.NONE))
            .addMixIn(Assessee.class, AssesseeJson.class)
            .addModule(new SimpleModule("engine-record-keys")
                    .addKeySerializer(TaxYearId.class, key(year -> String.valueOf(year.startYear())))
                    .addKeySerializer(RegimeCode.class, key(RegimeCode::value))
                    .addKeySerializer(ComponentCode.class, key(ComponentCode::value))
                    .addKeySerializer(DeclarationCode.class, key(DeclarationCode::value)))
            .build();

    private EngineRecordsJson() {
    }

    /** The engine's sealed type, named in JSON from here because {@code tax.engine} holds no JSON of its own inputs. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.SIMPLE_NAME)
    @JsonSubTypes({@JsonSubTypes.Type(Individual.class), @JsonSubTypes.Type(Huf.class)})
    private interface AssesseeJson {
    }

    private static <T> ValueSerializer<T> key(Function<T, String> name) {
        return new ValueSerializer<>() {
            @Override
            public void serialize(T value, JsonGenerator generator, SerializationContext context) {
                generator.writeName(name.apply(value));
            }
        };
    }

    public static String text(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    /** Empty where the text was written before the record last changed shape: it no longer says what a computation would read. */
    public static <T> Optional<T> read(String text, Class<T> type) {
        try {
            return Optional.of(MAPPER.readValue(text, type));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    /** The parts of a draft's document that differ, as the paths a patch names them by, such as {@code /entered/tenancies}. */
    public static List<String> changedEntries(EngineInputs before, EngineInputs after) {
        return Stream.of(changed("/entered/", before.entered(), after.entered()), changed("/brought/", before.ledgers(), after.ledgers()),
                changed("/filing/", before.filing(), after.filing())).flatMap(List::stream).toList();
    }

    private static List<String> changed(String at, Object before, Object after) {
        JsonNode then = MAPPER.valueToTree(before);
        return MAPPER.<JsonNode>valueToTree(after).properties().stream().filter(part -> !part.getValue().equals(then.get(part.getKey())))
                .map(part -> at + part.getKey()).toList();
    }
}
