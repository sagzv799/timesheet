package io.github.sagzv799.timesheet.config;

import org.flywaydb.core.api.callback.Callback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Where the app connects as its own limited database role (AWS), Flyway runs as the owner and then
 * sets that role's password. Locally and in tests the property isn't set and nothing changes.
 */
@Configuration
class DatabaseRoleConfig {

    @Bean
    @ConditionalOnProperty("app.database.app-role-password")
    Callback appRolePasswordCallback(@Value("${app.database.app-role-password}") String password) {
        return new AppRolePasswordCallback(password);
    }
}
