package io.github.sagzv799.timesheet.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;

/**
 * After every migration run, as the database owner, gives the app's role ({@code timesheet_app}, from
 * V3) its login and password. Only registered where the app connects as that role (the aws profile),
 * with the password from Secrets Manager.
 *
 * <p>Done here rather than in a migration so the password never lands in a migration file or in
 * Flyway's history. Run on every start, so changing the secret and redeploying rotates it.
 */
public final class AppRolePasswordCallback implements Callback {

    static final String ROLE = "timesheet_app";

    private final String password;

    public AppRolePasswordCallback(String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("app.database.app-role-password is set but empty");
        }
        this.password = password;
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            setPassword(context.getConnection(), password);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not set the password of database role " + ROLE, e);
        }
    }

    @Override
    public String getCallbackName() {
        return "appRolePassword";
    }

    /** {@code ALTER ROLE} can't take a bind parameter, so let Postgres quote the password itself. */
    static void setPassword(Connection connection, String password) throws SQLException {
        String alterRole;
        try (PreparedStatement quote = connection.prepareStatement(
                "select format('ALTER ROLE %I WITH LOGIN PASSWORD %L', ?, ?)")) {
            quote.setString(1, ROLE);
            quote.setString(2, password);
            try (ResultSet rs = quote.executeQuery()) {
                rs.next();
                alterRole = rs.getString(1);
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(alterRole);
        }
    }
}
