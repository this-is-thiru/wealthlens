package com.thiru.wealthlens.shared.exception;

import com.thiru.wealthlens.shared.exception.RequestRefusal.Reason;
import com.thiru.wealthlens.shared.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.log4j.Log4j2;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

@Log4j2
@RestControllerAdvice
public class ControllerAdviser {

    /** Where the application's own classes live: a message thrown from one of them was written for the caller (W-388b). */
    private static final String APPLICATION_PACKAGE = "com.thiru.wealthlens.";

    /**
     * Our own refusal is told in its own words. One the JDK or a library threw ("No enum constant …", "For input string") means
     * our code let a caller's value through unchecked, so it is logged as a failure and the caller is given the id to quote (W-388b).
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(IllegalArgumentException ex, HttpServletRequest request) {
        if (isOurs(ex)) {
            refused(ex);
            return problem(HttpStatus.BAD_REQUEST.value(), ex.getMessage(), request);
        }
        failed(ex);
        return problem(HttpStatus.BAD_REQUEST.value(), quotingTheRequestId("The request could not be accepted."), request);
    }

    /**
     * A refusal with its facts beside the sentence, so a front end can say it in its own words (W-718). The log keeps the code
     * alone: the sentence can quote the caller's own figures (W-896).
     */
    @ExceptionHandler(ExplainedRefusalException.class)
    public ResponseEntity<ProblemDetail> handleExplainedRefusal(ExplainedRefusalException ex, HttpServletRequest request) {
        refused(ex.getFacts().getClass().getSimpleName() + " " + ex.getFacts().reason());
        ResponseEntity<ProblemDetail> answer = problem(HttpStatus.BAD_REQUEST.value(), ex.getMessage(), request);
        answer.getBody().setProperty("refusal", ex.getFacts());
        return answer;
    }

    /**
     * A body the server cannot read is the caller's to correct; the answer names the field and what it accepts, never the
     * parser's own text, which names library settings and controller signatures (W-305).
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
        if (ex.getCause() != null && ex.getCause().getCause() instanceof ExplainedRefusalException explained) {
            return handleExplainedRefusal(explained, request);
        }
        if (ex.getCause() != null && ex.getCause().getCause() instanceof BadRequestException refusal) {
            return handleBadRequest(refusal, request);
        }
        Optional<FieldFault> fault = unreadableField(ex.getCause());
        String needed = fault.map(field -> field.sentence("Field")).orElseGet(() -> unreadable(ex.getCause()));
        RequestRefusal facts = fault.map(field -> RequestRefusal.of(List.of(field)))
                .orElseGet(() -> RequestRefusal.of(ex.getCause() == null ? Reason.BODY_MISSING : Reason.BODY_NOT_READABLE));
        refused(needed);
        return problem(needed + butWas(ex), facts, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingServletRequestParameterException(MissingServletRequestParameterException ex, HttpServletRequest request) {
        refused(ex);
        String message = "Required request parameter '" + ex.getParameterName() + "' is not present";
        return problem(message, missing(ex.getParameterName()), request);
    }

    /** A value that is not of its parameter's type is the caller's to correct, so the answer names what is accepted (W-263). */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        Class<?> type = ex.getParameter().nestedIfOptional().getNestedParameterType();
        FieldFault fault = FieldFault.notOfType(ex.getName(), type);
        String needed = fault.sentence("Parameter");
        refused(needed);
        return problem(needed + butWas(ex.getValue()), RequestRefusal.of(List.of(fault)), request);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ProblemDetail> handleMissingPart(MissingServletRequestPartException ex, HttpServletRequest request) {
        refused(ex);
        String message = "Required part '" + ex.getRequestPartName() + "' is not present";
        return problem(message, missing(ex.getRequestPartName()), request);
    }

    /** Told from the request and the route, not in Spring's words, and naming what the route does accept (W-388b). */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        refused(ex);
        String[] supported = ex.getSupportedMethods();
        String message = "This route does not accept " + ex.getMethod()
                + (supported == null || supported.length == 0 ? "" : "; it accepts " + String.join(", ", supported));
        return problem(HttpStatus.METHOD_NOT_ALLOWED.value(), message, request);
    }

    /** Told from the request and the route, not in Spring's words; a wildcard type is not one a caller can send (W-388b). */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        refused(ex);
        String sent = ex.getContentType() == null ? "a body without a content type" : ex.getContentType().getType() + "/" + ex.getContentType().getSubtype();
        String accepted = concrete(ex.getSupportedMediaTypes());
        String message = "This route does not read " + sent + (accepted.isEmpty() ? "" : "; send " + accepted);
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(), message, request);
    }

    /**
     * An answer asked for in a format the route does not write (W-907): the caller's to change, so 406, not a 500. What was asked for is
     * not repeated, since the header may be no format at all.
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(HttpMediaTypeNotAcceptableException ex, HttpServletRequest request) {
        String written = concrete(ex.getSupportedMediaTypes());
        String message = "This route does not answer in the format asked for" + (written.isEmpty() ? "" : "; it answers in " + written);
        refused(message);
        return problem(HttpStatus.NOT_ACCEPTABLE.value(), message, request);
    }

    /** A file past {@code spring.servlet.multipart.max-file-size}: the caller's to fix, so 400, not a 500 (W-131d1). */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> handleUploadTooLarge(MaxUploadSizeExceededException ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.BAD_REQUEST.value(), "The file is larger than the " + ex.getMaxUploadSize()
                + " bytes an upload may be", request);
    }

    /**
     * A multipart body that cannot be parsed, such as a part cut off mid-stream: the caller's to send again, so 400 (W-415).
     * A file past the size limit is the subclass above, answered by its own handler.
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableUpload(MultipartException ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.BAD_REQUEST.value(), "The upload could not be read as multipart form data", request);
    }

    /** Our refusal (a refresh token) keeps its words; Spring's sign-in refusal, "Bad credentials", is told in ours (W-388b). */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ProblemDetail> handleUnauthorized(BadCredentialsException ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.UNAUTHORIZED.value(), isOurs(ex) ? ex.getMessage() : "The email or password is not correct", request);
    }

    /**
     * A body missing what its type requires (W-358d4), or a list's filter of the wrong type (W-905): 400 naming each field, in field
     * order, then each constraint on the whole body by its message; a refusal naming neither still answers 400, not a 500 (W-388b).
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<FieldError> fields = ex.getBindingResult().getFieldErrors().stream().sorted(Comparator.comparing(FieldError::getField)).toList();
        List<ObjectError> wholeBody = ex.getBindingResult().getGlobalErrors();
        refused(invalid(fields, wholeBody, error -> ""));
        String message = invalid(fields, wholeBody, error -> FieldFault.isOfAnotherType(error) ? butWas(error.getRejectedValue()) : "");
        return problem(message, RequestRefusal.of(fields.stream().map(FieldFault::of).toList()), request);
    }

    /** @param sent what is said of the value sent, which the log leaves out */
    private static String invalid(List<FieldError> fields, List<ObjectError> wholeBody, Function<FieldError, String> sent) {
        String errors = Stream.concat(
                fields.stream().map(error -> FieldFault.of(error).sentence(FieldFault.isOfAnotherType(error) ? "parameter" : "field") + sent.apply(error)),
                wholeBody.stream().map(ObjectError::getDefaultMessage)).collect(Collectors.joining("; "));
        return errors.isEmpty() ? "The request body is not valid" : Character.toUpperCase(errors.charAt(0)) + errors.substring(1);
    }

    /** Over a limit on attempts (W-358d2): 429, with how long to wait. */
    @ExceptionHandler(TooManyAttemptsException.class)
    public ResponseEntity<ProblemDetail> handleTooManyAttempts(TooManyAttemptsException ex, HttpServletRequest request) {
        refused(ex);
        ResponseEntity<ProblemDetail> answer = problem(HttpStatus.TOO_MANY_REQUESTS.value(), ex.getMessage(), request);
        return ResponseEntity.status(answer.getStatusCode()).header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, ex.getRetryAfter().toSeconds())))
                .body(answer.getBody());
    }

    /** Our refusal keeps its words; Spring's method security says only "Access Denied", told in ours (W-388b). */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleForbidden(AccessDeniedException ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.FORBIDDEN.value(), isOurs(ex) ? ex.getMessage() : "This account may not do this", request);
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleServiceUnavailable(Exception ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.SERVICE_UNAVAILABLE.value(), ex.getMessage(), request);
    }

    @ExceptionHandler(TradeCollisionException.class)
    public ResponseEntity<ProblemDetail> handleConflict(Exception ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.CONFLICT.value(), ex.getMessage(), request);
    }

    /** Spring's text names a "static resource"; the path is already the answer's {@code instance} (W-388b). */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(NoResourceFoundException ex, HttpServletRequest request) {
        refused(ex);
        return problem(HttpStatus.NOT_FOUND.value(), "No route answers this path", request);
    }

    /** A disconnect can surface during conversion or flush. An empty ModelAndView avoids writing to the closed connection. */
    @ExceptionHandler({HttpMessageNotWritableException.class, AsyncRequestNotUsableException.class})
    public Object handleResponseWriteFailure(Exception ex, HttpServletRequest request) {
        if (DisconnectedClientHelper.isClientDisconnectedException(ex)) {
            log.debug("Client disconnected while writing the HTTP response");
            return new ModelAndView();
        }
        return handleGenericException(ex, request);
    }

    /**
     * An unexpected failure (W-364): its message names the code's insides — classes, nulls — so it goes only to the log, and the caller
     * is told it failed and given the request's id to quote (W-358d1).
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGenericException(Exception ex, HttpServletRequest request) {
        failed(ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR.value(), quotingTheRequestId("Something went wrong."), request);
    }

    /** The sentence, and the request's id for the caller to quote when there is one (W-358d1). */
    private static String quotingTheRequestId(String sentence) {
        return RequestIdFilter.current().map(id -> sentence + " Quote " + RequestIdFilter.HEADER + " " + id + " when you report it.")
                .orElse(sentence);
    }

    /** Thrown by the application's own code rather than the JDK or a library; an exception with no trace is not known to be ours. */
    private static boolean isOurs(Throwable ex) {
        StackTraceElement[] trace = ex.getStackTrace();
        return trace.length > 0 && trace[0].getClassName().startsWith(APPLICATION_PACKAGE);
    }

    /** Every error as RFC 9457 {@code ProblemDetail} (W-359a): the status, its reason as the title, the message, the path. */
    private static ResponseEntity<ProblemDetail> problem(int status, String message, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), message);
        problem.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.status(status).body(problem);
    }

    /** A request refused for what it holds: the sentence, and which fields to correct (W-908). */
    private static ResponseEntity<ProblemDetail> problem(String message, RequestRefusal facts, HttpServletRequest request) {
        ResponseEntity<ProblemDetail> answer = problem(HttpStatus.BAD_REQUEST.value(), message, request);
        answer.getBody().setProperty("refusal", facts);
        return answer;
    }

    private static RequestRefusal missing(String field) {
        return RequestRefusal.of(List.of(FieldFault.of(field, FieldFault.Reason.MISSING, "is not present")));
    }

    private static String concrete(List<MediaType> types) {
        return types.stream().filter(MediaType::isConcrete).map(MediaType::toString).distinct().collect(Collectors.joining(" or "));
    }

    /** The one field the body could not be read at, where it is one field's fault. */
    private static Optional<FieldFault> unreadableField(Throwable cause) {
        return switch (cause) {
            case UnrecognizedPropertyException unknown -> Optional.of(
                    FieldFault.of(path(unknown), FieldFault.Reason.FIELD_NOT_KNOWN, "is not one this request accepts"));
            case InvalidFormatException format -> Optional.of(FieldFault.notOfType(path(format), format.getTargetType()));
            case MismatchedInputException mismatch when mismatch.getTargetType() != null && !mismatch.getPath().isEmpty() ->
                    Optional.of(FieldFault.notOfType(path(mismatch), mismatch.getTargetType()));
            case null, default -> Optional.empty();
        };
    }

    /** What the body needs where no one field is at fault. */
    private static String unreadable(Throwable cause) {
        return switch (cause) {
            case null -> "The request body is missing";
            case MismatchedInputException mismatch when mismatch.getTargetType() != null ->
                    "The request body must be a JSON " + (isList(mismatch.getTargetType()) ? "array" : "object");
            case StreamReadException malformed when malformed.getLocation() != null -> "The request body is not valid JSON (line "
                    + malformed.getLocation().getLineNr() + ", column " + malformed.getLocation().getColumnNr() + ")";
            default -> "The request body could not be read";
        };
    }

    private static String butWas(HttpMessageNotReadableException ex) {
        return ex.getCause() instanceof InvalidFormatException format ? butWas(format.getValue()) : "";
    }

    /** The value sent, for the caller's answer alone: it may be a password or an amount, so no log line holds it (W-891). */
    private static String butWas(Object value) {
        return ", but was '" + value + "'";
    }

    private static boolean isList(Class<?> type) {
        return type.isArray() || Collection.class.isAssignableFrom(type);
    }

    /** The field as the caller wrote it: {@code rules[0].perLot}. */
    private static String path(JacksonException ex) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : ex.getPath()) {
            if (reference.getPropertyName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
            } else {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    /**
     * An answer the caller can act on, or an operator's deliberate state (W-370): WARN with the message only — a refused request
     * names no fault in the code, so its stack trace is noise, and ERROR is kept for what failed.
     */
    private static void refused(Exception ex) {
        refused(ex.getMessage());
    }

    /** For a refusal whose own message quotes what was sent, as Spring's and Jackson's do: logged in our words, without it (W-891). */
    private static void refused(String sentence) {
        log.warn(sentence);
    }

    /** An unexpected failure (W-364): ERROR with its stack trace, the only place the cause is kept. */
    private static void failed(Exception ex) {
        log.error(ex.getMessage(), ex);
    }
}
