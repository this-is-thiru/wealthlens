package com.thiru.wealthlens.identity.auth.config;

import com.thiru.wealthlens.identity.auth.dto.AccountRefusal;
import com.thiru.wealthlens.identity.auth.repository.UserDetailsRepository;
import com.thiru.wealthlens.shared.web.ApiZones;
import jakarta.annotation.Nonnull;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses an admin's call that names an email nobody has (W-873): answered, it reads as a person who holds nothing. It goes by the
 * route's own {@code {email}}, so a route added later is covered. The erasure lookup is left out, since an erased account has no
 * login and its record is what is asked for.
 */
@Configuration
@RequiredArgsConstructor
public class NamedAccountInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final UserDetailsRepository userDetailsRepository;

    @Override
    public boolean preHandle(@Nonnull HttpServletRequest request, @Nonnull HttpServletResponse response, @Nonnull Object handler) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
                && variables.get("email") instanceof String email && userDetailsRepository.findByEmail(email).isEmpty()) {
            throw AccountRefusal.of(AccountRefusal.Reason.NO_SUCH_ACCOUNT, "No account is registered with this email");
        }
        return true;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(ApiZones.VERSION + "/admin/**")
                .excludePathPatterns(ApiZones.VERSION + "/admin/privacy/erasure/users/**");
    }
}
