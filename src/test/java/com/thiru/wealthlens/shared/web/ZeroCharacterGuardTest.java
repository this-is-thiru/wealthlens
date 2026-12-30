package com.thiru.wealthlens.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartHttpServletRequest;

/** Which text is refused for a zero character, and which only looks like it (W-906). */
@Tag("unit")
class ZeroCharacterGuardTest {

    /** The character as JSON writes it: a backslash, then u0000. */
    private static final String ZERO = "\\" + "u0000";

    private static final String NEEDS = "must not hold a zero character, which a copied text can hide; type it again";

    private final ZeroCharacterGuard guard = new ZeroCharacterGuard();

    private String read(String body) throws IOException, NoSuchMethodException {
        MethodParameter parameter = new MethodParameter(String.class.getMethod("concat", String.class), 0);
        HttpInputMessage message = new MockHttpInputMessage(body.getBytes(StandardCharsets.UTF_8));
        HttpInputMessage kept = guard.beforeBodyRead(message, parameter, Object.class, JacksonJsonHttpMessageConverter.class);
        return new String(kept.getBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void beforeBodyRead_whenANestedTextHoldsAZero_refusesNamingItsPath() {
        assertThatThrownBy(() -> read("{\"rules\":[{\"code\":\"STT\"},{\"code\":\"a" + ZERO + "b\"}]}"))
                .isInstanceOf(ExplainedRefusalException.class).hasMessage("Field 'rules[1].code' " + NEEDS);
    }

    @Test
    void beforeBodyRead_whenAListHoldsTheText_refusesNamingItsPlace() {
        assertThatThrownBy(() -> read("[{\"op\":\"replace\",\"value\":\"" + ZERO + "\"}]")).hasMessage("Field '[0].value' " + NEEDS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"name\":\"Meera\"}", "{\"name\":\"\"}", ""})
    void beforeBodyRead_whenNoTextHoldsAZero_givesTheBodyBackWhole(String body) throws Exception {
        assertThat(read(body)).isEqualTo(body);
    }

    @Test
    void beforeBodyRead_whenABackslashIsItselfEscaped_isNotAZero() throws Exception {
        // Given — an escaped backslash and then the letters u0000: seven characters of plain text
        String body = "{\"name\":\"\\" + ZERO + "\"}";

        // When / Then
        assertThat(read(body)).isEqualTo(body);
    }

    @Test
    void beforeBodyRead_whenTheBodyIsNotJson_isRefusedAsUnreadable() {
        assertThatThrownBy(() -> read("{\"name\": nope, \"code\":\"" + ZERO + "\"}")).isInstanceOf(HttpMessageNotReadableException.class);
    }

    @Test
    void preHandle_whenAFormFieldBesideAnUploadHoldsAZero_refusesNamingIt() {
        // Given — a multipart request carries its text fields as parameters, not in the query
        MockMultipartHttpServletRequest upload = new MockMultipartHttpServletRequest();
        upload.addParameter("accountHolderId", "a\0b");

        // When / Then
        assertThatThrownBy(() -> guard.preHandle(upload, new MockHttpServletResponse(), this))
                .isInstanceOf(ExplainedRefusalException.class).hasMessage("Parameter 'accountHolderId' " + NEEDS);
    }

    @Test
    void preHandle_whenTheQueryHoldsNoZero_letsTheRequestOn() {
        // Given — %2500 is a percent sign and then 00
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/stocks");
        request.setQueryString("search=%2500");
        request.addParameter("search", "%00");

        // When / Then
        assertThat(guard.preHandle(request, new MockHttpServletResponse(), this)).isTrue();
    }
}
