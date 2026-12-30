package com.thiru.wealthlens.shared.web;

import com.thiru.wealthlens.shared.exception.FieldFault;
import com.thiru.wealthlens.shared.exception.RequestRefusal;
import jakarta.annotation.Nonnull;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.data.autoconfigure.web.DataWebProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Pageable;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses a page number whose first row the database cannot count to (W-907): the query failed as a 500, and a number past Java's own
 * limit answered the first page. The last page allowed is the same for every page size, so a page turned to stays allowed.
 */
@Configuration
@RequiredArgsConstructor
public class PageNumberGuard implements HandlerInterceptor, WebMvcConfigurer {

    private static final Pattern DIGITS = Pattern.compile("\\d+");

    private final DataWebProperties dataWebProperties;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(@Nonnull HttpServletRequest request, @Nonnull HttpServletResponse response, @Nonnull Object handler) {
        if (handler instanceof HandlerMethod route && isPaged(route)) {
            String page = request.getParameter(dataWebProperties.getPageable().getPageParameter());
            int last = Integer.MAX_VALUE / dataWebProperties.getPageable().getMaxPageSize();
            if (page != null && DIGITS.matcher(page).matches() && new BigInteger(page).compareTo(BigInteger.valueOf(last)) > 0) {
                throw RequestRefusal.inField("Parameter", dataWebProperties.getPageable().getPageParameter(), FieldFault.Reason.TOO_LARGE,
                        "must be at most " + last);
            }
        }
        return true;
    }

    private static boolean isPaged(HandlerMethod route) {
        return Arrays.stream(route.getMethodParameters()).anyMatch(parameter -> parameter.getParameterType() == Pageable.class);
    }
}
