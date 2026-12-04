package io.github.sagzv799.timesheet.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.sagzv799.timesheet.IntegrationTest;

@IntegrationTest
class AppRolePasswordCallbackTest {

    @Autowired DataSource ownerDataSource;

    @AfterEach
    void lockTheRoleAgain() throws SQLException {
        try (Connection owner = ownerDataSource.getConnection()) {
            owner.createStatement().execute("ALTER ROLE timesheet_app NOLOGIN PASSWORD NULL");
        }
    }

    @Test
    void afterItRunsTheAppCanLogInWithThatPassword() throws SQLException {
        // A password with quotes and a semicolon: it must be quoted properly, not pasted into SQL.
        String password = "it's; a \"tricky\" one";
        String url;
        try (Connection owner = ownerDataSource.getConnection()) {
            url = owner.getMetaData().getURL();
            AppRolePasswordCallback.setPassword(owner, password);
        }

        try (Connection app = DriverManager.getConnection(url, "timesheet_app", password)) {
            assertThat(app.createStatement().executeQuery("select current_user").next()).isTrue();
        }
    }

    @Test
    void withoutItTheRoleCannotLogInAtAll() throws SQLException {
        String url;
        try (Connection owner = ownerDataSource.getConnection()) {
            url = owner.getMetaData().getURL();
        }
        assertThatThrownBy(() -> DriverManager.getConnection(url, "timesheet_app", "anything"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void anEmptyPasswordFailsAtStartupNotAtFirstLogin() {
        assertThatThrownBy(() -> new AppRolePasswordCallback(" ")).isInstanceOf(IllegalStateException.class);
    }
}
