package io.github.sagzv799.timesheet.admin;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import io.github.sagzv799.timesheet.api.ApiException;

/**
 * A date range an admin asks about, inclusive at both ends. Checked once, here: it must run forwards
 * and be at most 27 weeks (half a year plus slack), which keeps the overview and the export small.
 */
public record Period(LocalDate from, LocalDate to) {

    static final long MAX_DAYS = 27 * 7;

    public static Period of(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw ApiException.badRequest("bad_period", "Give both a start and an end date.");
        }
        if (to.isBefore(from)) {
            throw ApiException.badRequest("bad_period", "The period ends before it starts.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw ApiException.badRequest("period_too_long", "Pick a period of 27 weeks or less.");
        }
        return new Period(from, to);
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
