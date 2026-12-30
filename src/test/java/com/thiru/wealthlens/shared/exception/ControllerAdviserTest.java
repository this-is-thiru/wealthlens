package com.thiru.wealthlens.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.thiru.wealthlens.testsupport.LogCapture;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * A request the caller got wrong answers with its own status and says what is accepted (W-263). Each bound type the
 * controllers use has a parameter on the stub below; the expected messages are written from the parameter's name and
 * type, not from a run. A body the server cannot read answers the same way, naming the field (W-305).
 */
class ControllerAdviserTest {

    enum Frequency {
        ANNUALLY,
        QUARTERLY
    }

    @RestController
    static class Stub {

        /** An unexpected failure whose message names the code's insides, as the perform's did before W-358d4. */
        @GetMapping("/fails")
        String fails() {
            throw new IllegalStateException("Cannot invoke \"com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType.ordinal()\"");
        }

        @GetMapping("/disconnected")
        void disconnected(HttpServletResponse response) throws IOException {
            response.getWriter().write("partial response");
            response.flushBuffer();
            throw new HttpMessageNotWritableException("Could not write JSON", new IllegalStateException("While writing a property",
                    new AsyncRequestNotUsableException("ServletOutputStream failed to write", new IOException("Broken pipe"))));
        }

        @GetMapping("/disconnected-on-flush")
        void disconnectedOnFlush(HttpServletResponse response) throws IOException {
            response.getWriter().write("partial response");
            response.flushBuffer();
            throw new AsyncRequestNotUsableException("ServletResponse failed to flushBuffer",
                    new ClientAbortException(new IOException("Broken pipe")));
        }

        @GetMapping("/unwritable")
        String unwritable() {
            throw new HttpMessageNotWritableException("Could not write JSON", new IllegalStateException("A getter failed"));
        }

        @GetMapping("/refused")
        String refused() {
            throw new IllegalArgumentException("A trade must name its stock code");
        }

        /** A caller's value handed to the JDK unchecked, as `Enum.valueOf` on a request field would be. */
        @GetMapping("/unchecked-constant")
        String uncheckedConstant() {
            return Frequency.valueOf("MONTHLY").name();
        }

        @GetMapping("/unchecked-number")
        String uncheckedNumber() {
            return String.valueOf(Integer.parseInt("abc"));
        }

        @GetMapping("/our-credentials")
        String ourCredentials() {
            throw new BadCredentialsException("The refresh token is not valid; sign in again");
        }

        @GetMapping("/spring-credentials")
        String springCredentials() {
            throw thrownBySpring(new BadCredentialsException("Bad credentials"));
        }

        @GetMapping("/our-denial")
        String ourDenial() {
            throw new AccessDeniedException("Only the account's owner may read its receipts");
        }

        @GetMapping("/spring-denial")
        String springDenial() {
            throw thrownBySpring(new AccessDeniedException("Access Denied"));
        }

        @GetMapping("/switched-off")
        String switchedOff() {
            throw new ServiceUnavailableException("The charge engine is switched off");
        }

        @GetMapping("/collided")
        String collided() {
            throw new TradeCollisionException("The trade collided on every attempt", new IllegalStateException("write conflict"));
        }

        @GetMapping("/years/{taxYear}")
        String year(@PathVariable int taxYear) {
            return "year";
        }

        @GetMapping("/bound")
        String bound(@RequestParam(defaultValue = "true") boolean dryRun,
                @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate billedThrough,
                @RequestParam @DateTimeFormat(pattern = "yyyy-MM-dd") Optional<LocalDate> asOf,
                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime recordedBefore,
                @RequestParam(required = false) Frequency frequency, @RequestParam(defaultValue = "0") long offset) {
            return "bound";
        }

        /** A list's filter, bound whole from the parameters (W-905). */
        @GetMapping("/filtered")
        String filtered(Filter filter) {
            return "filtered";
        }

        @GetMapping("/named")
        String named(@RequestParam String name) {
            return "named";
        }

        @GetMapping(value = "/sheet", produces = MediaType.APPLICATION_PDF_VALUE)
        byte[] sheet() {
            return new byte[0];
        }

        @PostMapping("/upload")
        String upload(@RequestParam("file") MultipartFile file) {
            return "upload";
        }

        @GetMapping("/too-large")
        String tooLarge() {
            throw new MaxUploadSizeExceededException(22_020_096L);
        }

        @PostMapping(value = "/body", consumes = MediaType.APPLICATION_JSON_VALUE)
        String body(@RequestBody String body) {
            return "body";
        }

        @PostMapping(value = "/order", consumes = MediaType.APPLICATION_JSON_VALUE)
        String order(@RequestBody Order order) {
            return "order";
        }

        @PostMapping(value = "/dates", consumes = MediaType.APPLICATION_JSON_VALUE)
        String dates(@RequestBody List<LocalDate> dates) {
            return "dates";
        }

        @PostMapping(value = "/holder", consumes = MediaType.APPLICATION_JSON_VALUE)
        String holder(@RequestBody Holder holder) {
            return "holder";
        }
    }

    /** A body that refuses one of its fields as it is read, as {@code AssetRequest} refuses a holder named in words (W-502a). */
    static class Holder {

        @JsonSetter("accountHolder")
        void refuse(String name) {
            throw new BadRequestException("A trade names its account holder by accountHolderId, not by name");
        }
    }

    record Rule(String code, boolean perLot) {
    }

    record Filter(Frequency frequency, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, Boolean sold, Integer year) {
    }

    record Order(double price, Frequency frequency, LocalDate tradeDate, List<Rule> rules) {
    }

    /** As Spring Security's own refusal arrives: its top frame is in Spring, not in this application. */
    private static <T extends RuntimeException> T thrownBySpring(T ex) {
        ex.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("org.springframework.security.authentication.dao.DaoAuthenticationProvider", "authenticate", null, -1)});
        return ex;
    }

    /** Bound as the application binds a body: an unknown field and a null primitive are refused, not defaulted; an error's facts are its own members. */
    private static final JsonMapper STRICT = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Stub()).setControllerAdvice(new ControllerAdviser())
            .setMessageConverters(new StringHttpMessageConverter(), new JacksonJsonHttpMessageConverter(STRICT)).build();

    private void expectBodyRefusal(String uri, String body, String message) throws Exception {
        mvc.perform(post(uri).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.detail").value(message));
    }

    private void expectRefusal(String uri, String message) throws Exception {
        mvc.perform(get(uri)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(message));
    }

    @Test
    void handleResponseWriteFailure_whenClientDisconnected_leavesTheCommittedResponseAlone() throws Exception {
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            mvc.perform(get("/disconnected")).andExpect(status().isOk()).andExpect(content().string("partial response"));

            assertThat(logs.errors()).isEmpty();
            assertThat(logs.withTrace()).isEmpty();
        }
    }

    @Test
    void handleResponseWriteFailure_whenClientDisconnectsOnFlush_leavesTheCommittedResponseAlone() throws Exception {
        // Given
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            var result = mvc.perform(get("/disconnected-on-flush"));

            // Then
            result.andExpect(status().isOk()).andExpect(content().string("partial response"));
            assertThat(logs.errors()).isEmpty();
            assertThat(logs.withTrace()).isEmpty();
        }
    }

    @Test
    void handleResponseWriteFailure_whenSerializationFails_answers500WithProblemDetail() throws Exception {
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            mvc.perform(get("/unwritable")).andExpect(status().isInternalServerError())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Something went wrong."));

            assertThat(logs.errors()).containsExactly("ERROR Could not write JSON");
            assertThat(logs.withTrace()).isEqualTo(logs.errors());
        }
    }

    @Test
    void handleTypeMismatch_whenAnIntIsNotANumber_answers400NamingAWholeNumber() throws Exception {
        expectRefusal("/years/2026-27", "Parameter 'taxYear' must be a whole number, but was '2026-27'");
    }

    @Test
    void handleTypeMismatch_whenABooleanIsNeither_answers400NamingTrueOrFalse() throws Exception {
        expectRefusal("/bound?dryRun=maybe", "Parameter 'dryRun' must be true or false, but was 'maybe'");
    }

    @Test
    void handleTypeMismatch_whenADateIsNotOne_answers400NamingItsFormat() throws Exception {
        expectRefusal("/bound?billedThrough=01-11-2026",
                "Parameter 'billedThrough' must be a date as yyyy-MM-dd, but was '01-11-2026'");
    }

    @Test
    void handleTypeMismatch_whenAnOptionalDateIsNotOne_answers400NamingTheDateNotTheOptional() throws Exception {
        expectRefusal("/bound?asOf=June", "Parameter 'asOf' must be a date as yyyy-MM-dd, but was 'June'");
    }

    @Test
    void handleTypeMismatch_whenADateTimeIsNotOne_answers400NamingItsFormat() throws Exception {
        expectRefusal("/bound?recordedBefore=yesterday",
                "Parameter 'recordedBefore' must be a date and time as yyyy-MM-dd'T'HH:mm:ss, but was 'yesterday'");
    }

    @Test
    void handleTypeMismatch_whenAnEnumIsNotAConstant_answers400ListingTheConstants() throws Exception {
        expectRefusal("/bound?frequency=WEEKLY",
                "Parameter 'frequency' must be one of [ANNUALLY, QUARTERLY], but was 'WEEKLY'");
    }

    @Test
    void handleTypeMismatch_whenTheTypeHasNoWording_answers400NamingTheType() throws Exception {
        expectRefusal("/bound?offset=far", "Parameter 'offset' must be a long, but was 'far'");
    }

    @Test
    void handleTypeMismatch_whenEveryValueFits_isNotReached() throws Exception {
        mvc.perform(get("/bound?dryRun=false&billedThrough=2026-11-01&asOf=2026-11-11"
                + "&recordedBefore=2026-11-01T10:15:30&frequency=QUARTERLY&offset=3")).andExpect(status().isOk());
    }

    @Test
    void handleInvalidBody_whenAFilterIsOfTheWrongType_answers400NamingWhatItAccepts() throws Exception {
        // When / Then — W-905: "Failed to convert value of type 'java.lang.String' to required type …" until then
        expectRefusal("/filtered?frequency=WEEKLY", "Parameter 'frequency' must be one of [ANNUALLY, QUARTERLY], but was 'WEEKLY'");
        expectRefusal("/filtered?from=31-12-2026", "Parameter 'from' must be a date as yyyy-MM-dd, but was '31-12-2026'");
        expectRefusal("/filtered?sold=perhaps&year=soon",
                "Parameter 'sold' must be true or false, but was 'perhaps'; parameter 'year' must be a whole number, but was 'soon'");
    }

    @Test
    void handleInvalidBody_whenAFilterIsOfTheWrongType_logsWithoutTheValueSent() throws Exception {
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            mvc.perform(get("/filtered?from=hunter2")).andExpect(status().isBadRequest());

            // Then
            assertThat(logs.messages()).containsExactly("WARN Parameter 'from' must be a date as yyyy-MM-dd");
        }
    }

    @Test
    void refusal_whenAFieldOrParameterIsWrong_namesItWithItsCode() throws Exception {
        // When / Then — W-908: one request for each way a field is found wrong before the route runs
        expectFault(get("/filtered?frequency=WEEKLY"), "frequency", "VALUE_NOT_ACCEPTED")
                .andExpect(jsonPath("$.refusal.fields[0].accepted[1]").value("QUARTERLY"))
                .andExpect(jsonPath("$.refusal.fields[0].needs").value("must be one of [ANNUALLY, QUARTERLY]"));
        expectFault(get("/bound?billedThrough=June"), "billedThrough", "WRONG_FORMAT");
        expectFault(get("/named"), "name", "MISSING");
        expectFault(multipart("/upload"), "file", "MISSING");
        expectFault(json("/order", "{\"price\":\"abc\"}"), "price", "WRONG_FORMAT");
        expectFault(json("/order", "{\"price\":1,\"nope\":1}"), "nope", "FIELD_NOT_KNOWN");
        expectFault(json("/order", "{\"rules\":[{\"code\":\"STT\"}]}"), "rules[0].perLot", "WRONG_FORMAT");
    }

    @Test
    void refusal_whenTheWholeBodyIsWrong_givesACodeAndNoField() throws Exception {
        mvc.perform(post("/order").contentType(MediaType.APPLICATION_JSON)).andExpect(jsonPath("$.refusal.reason").value("BODY_MISSING"))
                .andExpect(jsonPath("$.refusal.fields").isEmpty());
        mvc.perform(json("/order", "{\"price\": }")).andExpect(jsonPath("$.refusal.reason").value("BODY_NOT_READABLE"));
        mvc.perform(json("/order", "[]")).andExpect(jsonPath("$.refusal.reason").value("BODY_NOT_READABLE"));
    }

    private static MockHttpServletRequestBuilder json(String uri, String body) {
        return post(uri).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions expectFault(RequestBuilder request, String field, String code) throws Exception {
        return mvc.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.refusal.reason").value("FIELDS_NOT_VALID"))
                .andExpect(jsonPath("$.refusal.fields.length()").value(1)).andExpect(jsonPath("$.refusal.fields[0].field").value(field))
                .andExpect(jsonPath("$.refusal.fields[0].reason").value(code));
    }

    @Test
    void handleNotAcceptable_whenTheRouteDoesNotWriteTheFormat_answers406NamingWhatItWrites() throws Exception {
        // Given — W-907: a 500 with a stack trace until then
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When / Then
            mvc.perform(get("/sheet").accept(MediaType.TEXT_XML)).andExpect(status().isNotAcceptable())
                    .andExpect(jsonPath("$.detail").value("This route does not answer in the format asked for; it answers in application/pdf"));
            assertThat(logs.errors()).isEmpty();
        }
    }

    @Test
    void handleMissingPart_whenTheUploadHasNoFile_answers400NamingThePart() throws Exception {
        mvc.perform(multipart("/upload")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Required part 'file' is not present"));
    }

    @Test
    void handleMethodNotAllowed_whenTheMethodIsNotServed_answers405() throws Exception {
        // When / Then — W-388b: Spring's "Request method 'POST' is not supported" gives way to what the route accepts
        mvc.perform(post("/years/2026")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405)).andExpect(jsonPath("$.title").value("Method Not Allowed"))
                .andExpect(jsonPath("$.detail").value("This route does not accept POST; it accepts GET"));
    }

    @Test
    void handleUnsupportedMediaType_whenTheBodyIsOfATypeNotRead_answers415() throws Exception {
        // When / Then — W-388b: the route consumes only JSON, so that is the one type named
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_PDF).content("x")).andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415)).andExpect(jsonPath("$.title").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.detail").value("This route does not read application/pdf; send application/json"));
    }

    @Test
    void handleBadRequest_whenTheJdkRefusesACallersValue_answers400WithoutItsText() throws Exception {
        // Given — W-388b: "No enum constant …ControllerAdviserTest.Frequency.MONTHLY" and "For input string" reached the caller
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When / Then
            expectRefusal("/unchecked-constant", "The request could not be accepted.");
            expectRefusal("/unchecked-number", "The request could not be accepted.");

            // Then — our code let the value through unchecked: a failure to find, so ERROR with its trace
            assertThat(logs.errors()).hasSize(2);
            assertThat(logs.withTrace()).isEqualTo(logs.errors());
            assertThat(logs.warnings()).isEmpty();
        }
    }

    @Test
    void handleBadRequest_whenTheJdkRefusesAndTheRequestHasAnId_namesItToQuote() throws Exception {
        // Given
        MDC.put("requestId", "0b7c2f4e-0000-4000-8000-000000000002");

        // When / Then
        try {
            expectRefusal("/unchecked-constant",
                    "The request could not be accepted. Quote X-Request-Id 0b7c2f4e-0000-4000-8000-000000000002 when you report it.");
        } finally {
            MDC.remove("requestId");
        }
    }

    @Test
    void handleBadRequest_whenOurCodeRefuses_answers400WithItsMessage() throws Exception {
        // When / Then
        expectRefusal("/refused", "A trade must name its stock code");
    }

    @Test
    void handleUnauthorized_whenOurCodeRefuses_answers401WithItsMessage() throws Exception {
        mvc.perform(get("/our-credentials")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("The refresh token is not valid; sign in again"));
    }

    @Test
    void handleUnauthorized_whenSpringRefusesASignIn_answers401InOurWords() throws Exception {
        mvc.perform(get("/spring-credentials")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("The email or password is not correct"));
    }

    @Test
    void handleForbidden_whenOurCodeRefuses_answers403WithItsMessage() throws Exception {
        mvc.perform(get("/our-denial")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only the account's owner may read its receipts"));
    }

    @Test
    void handleForbidden_whenSpringRefuses_answers403InOurWords() throws Exception {
        mvc.perform(get("/spring-denial")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("This account may not do this"));
    }

    @Test
    void handleInvalidBody_whenOnlyTheWholeBodyIsRefused_answers400NamingIt() throws Exception {
        // Given — a constraint on the whole body: no field error, which made charAt(0) fail as a 500 (W-388b)
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Object(), "window");
        result.reject("ordered", "must end after it starts");

        // When
        var answer = new ControllerAdviser().handleInvalidBody(invalid(result), new MockHttpServletRequest("POST", "/window"));

        // Then
        assertThat(answer.getStatusCode().value()).isEqualTo(400);
        assertThat(answer.getBody().getDetail()).isEqualTo("Must end after it starts");
    }

    @Test
    void handleInvalidBody_whenNothingIsNamed_answers400SayingSo() throws Exception {
        // Given
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Object(), "window");

        // When
        var answer = new ControllerAdviser().handleInvalidBody(invalid(result), new MockHttpServletRequest("POST", "/window"));

        // Then
        assertThat(answer.getStatusCode().value()).isEqualTo(400);
        assertThat(answer.getBody().getDetail()).isEqualTo("The request body is not valid");
    }

    private static MethodArgumentNotValidException invalid(BeanPropertyBindingResult result) throws NoSuchMethodException {
        Method order = Stub.class.getDeclaredMethod("order", Order.class);
        return new MethodArgumentNotValidException(new MethodParameter(order, 0), result);
    }

    @Test
    void handleUnreadableBody_whenThereIsNoBody_answers400SayingSo() throws Exception {
        mvc.perform(post("/order").contentType(MediaType.APPLICATION_JSON)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The request body is missing"));
    }

    @Test
    void handleUnreadableBody_whenTheBodyIsNotJson_answers400NamingWhereItBreaks() throws Exception {
        // `{"price": }` breaks at the closing brace, the 11th character of line 1
        expectBodyRefusal("/order", "{\"price\": }", "The request body is not valid JSON (line 1, column 11)");
    }

    @Test
    void handleUnreadableBody_whenANumberIsNotOne_answers400NamingTheFieldAndValue() throws Exception {
        expectBodyRefusal("/order", "{\"price\":\"abc\"}", "Field 'price' must be a number, but was 'abc'");
    }

    @Test
    void handleUnreadableBody_whenAFieldIsUnknown_answers400NamingIt() throws Exception {
        // price is given, so the record is not refused for a missing primitive before the unknown field is reached
        expectBodyRefusal("/order", "{\"price\":1,\"nope\":1}", "Field 'nope' is not one this request accepts");
    }

    @Test
    void handleUnreadableBody_whenAnEnumIsNotAConstant_answers400ListingTheConstants() throws Exception {
        expectBodyRefusal("/order", "{\"frequency\":\"WEEKLY\"}",
                "Field 'frequency' must be one of [ANNUALLY, QUARTERLY], but was 'WEEKLY'");
    }

    @Test
    void handleUnreadableBody_whenADateIsNotOne_answers400NamingItsFormat() throws Exception {
        expectBodyRefusal("/order", "{\"tradeDate\":\"2026-13-01\"}",
                "Field 'tradeDate' must be a date as yyyy-MM-dd, but was '2026-13-01'");
    }

    @Test
    void handleUnreadableBody_whenAPrimitiveIsNull_answers400NamingWhatItAccepts() throws Exception {
        expectBodyRefusal("/order", "{\"price\":null}", "Field 'price' must be a number");
    }

    @Test
    void handleUnreadableBody_whenANestedPrimitiveIsMissing_answers400NamingItsPath() throws Exception {
        expectBodyRefusal("/order", "{\"rules\":[{\"code\":\"STT\"}]}", "Field 'rules[0].perLot' must be true or false");
    }

    @Test
    void handleUnreadableBody_whenAnArrayIsSentForAnObject_answers400NamingTheShape() throws Exception {
        expectBodyRefusal("/order", "[]", "The request body must be a JSON object");
    }

    @Test
    void handleUnreadableBody_whenAnObjectIsSentForAList_answers400NamingTheShape() throws Exception {
        expectBodyRefusal("/dates", "{}", "The request body must be a JSON array");
    }

    @Test
    void handleUnreadableBody_whenTheBodyRefusesAField_answers400InTheBodysWords() throws Exception {
        expectBodyRefusal("/holder", "{\"accountHolder\":\"Self\"}",
                "A trade names its account holder by accountHolderId, not by name");
    }

    @Test
    void handleUploadTooLarge_whenAFileIsPastTheMultipartLimit_answers400NamingTheLimit() throws Exception {
        // 21 MB = 21 × 1,048,576 = 22,020,096 bytes
        expectRefusal("/too-large", "The file is larger than the 22020096 bytes an upload may be");
    }

    /** RFC 9457 (W-359a): every error is a {@code ProblemDetail} — its media type, status, title, detail and the path it answered. */
    @Test
    void anError_whenAnswered_isAProblemDetail() throws Exception {
        // When / Then — the 405 route the test above uses
        mvc.perform(post("/years/2026")).andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(405)).andExpect(jsonPath("$.title").value("Method Not Allowed"))
                .andExpect(jsonPath("$.detail").exists()).andExpect(jsonPath("$.instance").value("/years/2026"));
    }

    @Test
    void refusal_whenLogged_isAWarningWithoutATrace() throws Exception {
        // Given — W-370: a caller's mistake was logged at ERROR with its stack trace, so a deploy's ERROR count held refusals
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            mvc.perform(get("/refused")).andExpect(status().isBadRequest());
            mvc.perform(get("/years/2026-27")).andExpect(status().isBadRequest());

            // Then
            assertThat(logs.messages()).hasSize(2).allMatch(line -> line.startsWith("WARN "))
                    .contains("WARN A trade must name its stock code");
            assertThat(logs.errors()).isEmpty();
            assertThat(logs.withTrace()).isEmpty();
        }
    }

    @Test
    void refusal_whenItQuotesTheValueSent_isLoggedWithoutIt() throws Exception {
        // Given — W-891: Spring's and Jackson's own messages quote the value, so a refused password was in the log
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Rule("hunter2", true), "rule");
        result.addError(new FieldError("rule", "code", "hunter2", false, null, null, "must be longer"));
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When — a refused field, an unreadable field, a body that is not JSON and a wrong parameter
            new ControllerAdviser().handleInvalidBody(invalid(result), new MockHttpServletRequest("POST", "/order"));
            expectBodyRefusal("/order", "{\"price\":\"hunter2\"}", "Field 'price' must be a number, but was 'hunter2'");
            mvc.perform(post("/order").contentType(MediaType.APPLICATION_JSON).content("hunter2")).andExpect(status().isBadRequest());
            expectRefusal("/bound?dryRun=hunter2", "Parameter 'dryRun' must be true or false, but was 'hunter2'");

            // Then
            assertThat(logs.messages()).hasSize(4).noneMatch(line -> line.contains("hunter2")).contains("WARN Field 'code' must be longer",
                    "WARN Field 'price' must be a number", "WARN Parameter 'dryRun' must be true or false");
        }
    }

    private enum ShortReason {
        NOT_ENOUGH_SHARES
    }

    private record ShortSaleRefusal(ShortReason reason, double held) implements RefusalFacts {
    }

    @Test
    void explainedRefusal_whenLogged_isItsCodeWithoutTheSentence() {
        // Given — W-896: a refusal that has a code was logged by its sentence, which quotes the caller's own figures
        ExplainedRefusalException refused = new ExplainedRefusalException("Selling 4321 of ACME but only 1234 are held",
                new ShortSaleRefusal(ShortReason.NOT_ENOUGH_SHARES, 1234));
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            ProblemDetail answered = new ControllerAdviser().handleExplainedRefusal(refused, new MockHttpServletRequest("POST", "/trade")).getBody();

            // Then — the caller still gets the sentence and the facts
            assertThat(logs.messages()).containsExactly("WARN ShortSaleRefusal NOT_ENOUGH_SHARES");
            assertThat(answered.getDetail()).isEqualTo("Selling 4321 of ACME but only 1234 are held");
            assertThat(answered.getProperties()).containsEntry("refusal", refused.getFacts());
        }
    }

    @Test
    void operatorStateOrRetryableAnswer_whenLogged_isAWarning() throws Exception {
        // Given — W-370 C2a: an engine switched off (503) and a trade that collided on every retry (409) are not failures
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            mvc.perform(get("/switched-off")).andExpect(status().isServiceUnavailable());
            mvc.perform(get("/collided")).andExpect(status().isConflict());

            // Then
            assertThat(logs.messages()).containsExactly("WARN The charge engine is switched off",
                    "WARN The trade collided on every attempt");
            assertThat(logs.withTrace()).isEmpty();
        }
    }

    @Test
    void unexpectedFailure_whenLogged_isAnErrorWithItsTrace() throws Exception {
        // Given — a 500 is what the log's ERROR lines are for
        try (LogCapture logs = LogCapture.on(ControllerAdviser.class)) {
            // When
            mvc.perform(get("/fails")).andExpect(status().isInternalServerError());

            // Then
            assertThat(logs.errors()).hasSize(1);
            assertThat(logs.withTrace()).isEqualTo(logs.errors());
            assertThat(logs.warnings()).isEmpty();
        }
    }

    @Test
    void unexpectedFailure_whenAnswered_namesNoInternals() throws Exception {
        // When / Then — W-364: the message stays in the log; the caller is told only that it failed
        mvc.perform(get("/fails"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Something went wrong."));
    }

    @Test
    void unexpectedFailure_whenTheRequestHasAnId_namesItToQuote() throws Exception {
        // Given — the id RequestIdFilter puts on every request (W-358d1)
        MDC.put("requestId", "0b7c2f4e-0000-4000-8000-000000000001");

        // When / Then
        try {
            mvc.perform(get("/fails"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.detail").value("Something went wrong. Quote X-Request-Id 0b7c2f4e-0000-4000-8000-000000000001 when you report it."));
        } finally {
            MDC.remove("requestId");
        }
    }
}
