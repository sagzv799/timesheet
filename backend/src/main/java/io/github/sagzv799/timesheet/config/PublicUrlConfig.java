package io.github.sagzv799.timesheet.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Only where {@code app.public-url} is set (AWS). Runs before everything else, security included. */
@Configuration
class PublicUrlConfig {

    @Bean
    @ConditionalOnProperty("app.public-url")
    FilterRegistrationBean<PublicUrlFilter> publicUrlFilter(@Value("${app.public-url}") String publicUrl) {
        var registration = new FilterRegistrationBean<>(new PublicUrlFilter(publicUrl));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
