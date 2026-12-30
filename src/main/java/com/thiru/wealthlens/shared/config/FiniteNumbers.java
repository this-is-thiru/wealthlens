package com.thiru.wealthlens.shared.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.NumberDeserializers;
import tools.jackson.databind.module.SimpleModule;

/**
 * Refuses a request's number that is not one (W-951): Jackson reads "NaN", "Infinity" and a figure past the largest double as numbers, each
 * passes a check such as "above zero", and one saved in a trade stops every total it is in. Only Spring's HTTP mapper is customised, so what
 * is stored is read as before.
 */
@Configuration
public class FiniteNumbers {

    @Bean
    JsonMapperBuilderCustomizer finiteNumbersInRequests() {
        SimpleModule module = new SimpleModule("finite-numbers-in-requests");
        module.addDeserializer(Double.class, new FiniteDouble(Double.class, null));
        module.addDeserializer(Double.TYPE, new FiniteDouble(Double.TYPE, 0.0));
        return builder -> builder.addModule(module);
    }

    private static final class FiniteDouble extends NumberDeserializers.DoubleDeserializer {

        private FiniteDouble(Class<Double> type, Double whenNull) {
            super(type, whenNull);
        }

        @Override
        public Double deserialize(JsonParser parser, DeserializationContext context) {
            Double value = super.deserialize(parser, context);
            if (value != null && !Double.isFinite(value)) {
                throw context.weirdNumberException(value, Double.class, "not a finite number");
            }
            return value;
        }
    }
}
