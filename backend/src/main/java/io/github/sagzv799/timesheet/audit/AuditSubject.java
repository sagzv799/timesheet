package io.github.sagzv799.timesheet.audit;

/** What kind of row an audit entry is about. Stored by {@link #dbName()} in {@code audit_log.entity}. */
public enum AuditSubject {
    TIME_ENTRY("time_entry"),
    TIMESHEET("timesheet"),
    PERIOD_LOCK("period_lock"),
    USER("user"),
    PROJECT("project"),
    TASK("task");

    private final String dbName;

    AuditSubject(String dbName) {
        this.dbName = dbName;
    }

    public String dbName() {
        return dbName;
    }
}
