package io.github.sagzv799.timesheet.timesheet;

public enum TimesheetStatus {
    /** The owner can still add, edit and delete entries. */
    OPEN,
    /** Handed in. Entries are frozen until an admin reopens the week. */
    SUBMITTED
}
