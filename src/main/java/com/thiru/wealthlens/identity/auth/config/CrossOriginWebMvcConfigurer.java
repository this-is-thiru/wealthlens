package com.thiru.wealthlens.identity.auth.config;

import com.thiru.wealthlens.shared.web.RequestIdFilter;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CrossOriginWebMvcConfigurer implements WebMvcConfigurer {

    /**
     * The headers of an answer that a front end on another origin reads; a browser hides every other from it (W-703). The count of
     * held trades is named here by its text, since this module may not use {@code portfolio}.
     */
    private static final String[] READ_BY_A_FRONT_END = {"X-Held-Trades", HttpHeaders.ETAG, HttpHeaders.RETRY_AFTER, RequestIdFilter.HEADER};

    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**").allowedOrigins("*").allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE")
                .exposedHeaders(READ_BY_A_FRONT_END);
    }
}
