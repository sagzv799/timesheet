package io.github.sagzv799.timesheet.rules;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * Weeks run Monday to Sunday (ISO). Everything that groups by week goes through here so there is
 * exactly one definition of "which week is this date in".
 */
public final class WeekMath {

    private WeekMath() {
    }

    /** The Monday of the week containing {@code date}. */
    public static LocalDate weekStart(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** The Sunday of the week containing {@code date}. */
    public static LocalDate weekEnd(LocalDate date) {
        return weekStart(date).plusDays(6);
    }

    public static boolean isWeekStart(LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.MONDAY;
    }

    /** The seven days of the week containing {@code date}, Monday first. */
    public static List<LocalDate> daysOfWeek(LocalDate date) {
        LocalDate monday = weekStart(date);
        return monday.datesUntil(monday.plusDays(7)).toList();
    }

    /**
     * Mondays of every week that overlaps {@code from..to} (inclusive), oldest first. Used by the admin
     * overview: asking for "December" includes the week that starts in late November.
     */
    public static List<LocalDate> weekStartsCovering(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("Range ends before it starts: " + from + " to " + to);
        }
        List<LocalDate> mondays = new ArrayList<>();
        for (LocalDate monday = weekStart(from); !monday.isAfter(to); monday = monday.plusWeeks(1)) {
            mondays.add(monday);
        }
        return mondays;
    }
}
