package com.thiru.wealthlens.shared.web;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.FieldFault;
import com.thiru.wealthlens.shared.exception.RequestRefusal;
import jakarta.annotation.Nonnull;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.multipart.MultipartRequest;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses text holding a zero character (W-906): PostgreSQL stores none, so a search or a name with one, as a bad copy can leave, failed
 * as a 500. It reads every JSON body and parameter, whatever type the route binds; an uploaded file is not read here.
 */
@ControllerAdvice
public class ZeroCharacterGuard extends RequestBodyAdviceAdapter implements HandlerInterceptor, WebMvcConfigurer {

    private static final String NEEDS = "must not hold a zero character, which a copied text can hide; type it again";

    /** JSON allows the character only escaped, so a body without this text holds none and is not parsed twice. */
    private static final String ESCAPED = "\\" + "u0000";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(@Nonnull HttpServletRequest request, @Nonnull HttpServletResponse response, @Nonnull Object handler) {
        String query = request.getQueryString();
        if (request instanceof MultipartRequest || query != null && query.contains("%00")) {
            request.getParameterMap().forEach((name, values) -> {
                if (Arrays.stream(values).anyMatch(ZeroCharacterGuard::holdsZero)) {
                    throw refusal("Parameter", name);
                }
            });
        }
        return true;
    }

    @Override
    public boolean supports(@Nonnull MethodParameter parameter, @Nonnull Type targetType,
            @Nonnull Class<? extends HttpMessageConverter<?>> converterType) {
        return JacksonJsonHttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public HttpInputMessage beforeBodyRead(@Nonnull HttpInputMessage message, @Nonnull MethodParameter parameter, @Nonnull Type targetType,
            @Nonnull Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        byte[] body = message.getBody().readAllBytes();
        HttpInputMessage kept = new ReadBody(body, message.getHeaders());
        if (new String(body, StandardCharsets.ISO_8859_1).contains(ESCAPED)) {
            requireNoZero(body, kept);
        }
        return kept;
    }

    private static void requireNoZero(byte[] body, HttpInputMessage message) {
        try (JsonParser parser = JSON.createParser(body)) {
            for (JsonToken token = parser.nextToken(); token != null; token = parser.nextToken()) {
                if ((token == JsonToken.VALUE_STRING || token == JsonToken.PROPERTY_NAME) && holdsZero(parser.getString())) {
                    throw refusal("Field", path(parser.streamReadContext()));
                }
            }
        } catch (JacksonException malformed) {
            throw new HttpMessageNotReadableException("The body is not JSON", malformed, message);
        }
    }

    private static boolean holdsZero(String text) {
        return text.indexOf('\0') >= 0;
    }

    private static ExplainedRefusalException refusal(String part, String field) {
        return RequestRefusal.inField(part, field, FieldFault.Reason.ZERO_CHARACTER, NEEDS);
    }

    /** The field as the caller wrote it: {@code rules[0].code}. */
    private static String path(TokenStreamContext context) {
        if (context.getParent() == null) {
            return "";
        }
        String parent = path(context.getParent());
        if (context.inArray()) {
            return parent + "[" + context.getCurrentIndex() + "]";
        }
        return parent.isEmpty() ? context.currentName() : parent + "." + context.currentName();
    }

    /** The body again, for the converter to read. */
    private record ReadBody(byte[] body, HttpHeaders headers) implements HttpInputMessage {

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }
}
