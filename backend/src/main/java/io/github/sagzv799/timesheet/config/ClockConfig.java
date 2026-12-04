package io.github.sagzv799.timesheet.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One clock for the whole app. Code that needs "now" asks for this instead of calling
 * {@code Instant.now()}, so tests can pin time (submission times, timer durations, audit timestamps).
 */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
