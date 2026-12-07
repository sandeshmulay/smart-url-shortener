package com.linksnap.linksnap.config;

import com.linksnap.linksnap.ratelimit.LinkCreationRateLimitInterceptor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC setup. Enables its own properties so that {@code @WebMvcTest} slices, which
 * include WebMvcConfigurers but not {@code @ConfigurationPropertiesScan}, get them too.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitProperties.class)
public class WebConfig implements WebMvcConfigurer {

    private final RateLimitProperties rateLimitProperties;

    private final LinkCreationRateLimitInterceptor linkCreationRateLimitInterceptor;

    public WebConfig(RateLimitProperties rateLimitProperties,
                     LinkCreationRateLimitInterceptor linkCreationRateLimitInterceptor) {
        this.rateLimitProperties = rateLimitProperties;
        this.linkCreationRateLimitInterceptor = linkCreationRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (rateLimitProperties.enabled()) {
            registry.addInterceptor(linkCreationRateLimitInterceptor).addPathPatterns("/api/urls");
        }
    }
}
