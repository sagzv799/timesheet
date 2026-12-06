package io.github.sagzv799.timesheet.rules;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what people type into whole minutes, and minutes back into hours for display and export.
 *
 * <p>Accepted input (spaces and case ignored):
 * <ul>
 *   <li>{@code 1.5}, {@code .75}, {@code 8}: hours. A bare number means hours, because that's how
 *       people talk about timesheets ("I did 8 on ACME").</li>
 *   <li>{@code 1:30}: hours and minutes.</li>
 *   <li>{@code 90m}, {@code 2h}, {@code 1h30m}, {@code 1h 30}: explicit units.</li>
 * </ul>
 *
 * <p>Results are rounded <b>up</b> to the next 15 minutes, the billing unit: 1h05 becomes 1h15. Rounding
 * up rather than to nearest is the usual consultancy convention (a started quarter is a billed quarter)
 * and means a 5-minute call doesn't vanish. Anything that comes out at zero, or over 24 hours, is
 * rejected. Decimal hours are computed with {@link BigDecimal}, so 0.1 h is exactly 6 minutes.
 */
public final class Durations {

    public static final int INCREMENT_MINUTES = 15;
    public static final int MAX_MINUTES = 24 * 60;

    private static final Pattern DECIMAL_HOURS = Pattern.compile("(\\d+(?:\\.\\d+)?|\\.\\d+)h?");
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,3}):([0-5]\\d)");
    private static final Pattern UNITS = Pattern.compile("(?:(\\d{1,3})h)?(?:(\\d{1,5})m?)?");
    // Digit caps keep absurd input (99999999999:00) a friendly "couldn't read" instead of an overflow.
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);

    private Durations() {
    }

    /**
     * Parses a typed duration into minutes, rounded up to the next 15.
     *
     * @throws InvalidDurationException with a message fit to show the user
     */
    public static int parse(String input) {
        if (input == null || input.isBlank()) {
            throw new InvalidDurationException("Enter a duration, like 1.5 or 1:30");
        }
        String text = input.strip().toLowerCase(Locale.ROOT).replace(" ", "");
        int minutes = parseMinutes(text, input);
        return validated(roundUp(minutes), input);
    }

    /** Rounds up to the next multiple of 15. Zero stays zero; negatives are not expected here. */
    public static int roundUp(int minutes) {
        return Math.ceilDiv(minutes, INCREMENT_MINUTES) * INCREMENT_MINUTES;
    }

    /** 90 → 1.50. Two decimals, for CSV export and totals. */
    public static BigDecimal toHours(int minutes) {
        return BigDecimal.valueOf(minutes).divide(SIXTY, 2, RoundingMode.HALF_UP);
    }

    /**
     * 90 → "1h 30m", 600 → "10h", 15 → "15m". For display, the same way the web app shows durations:
     * units spelled out, so 7:30 can't be misread as minutes and seconds.
     */
    public static String format(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (h == 0) {
            return m == 0 ? "0h" : m + "m";
        }
        return m == 0 ? h + "h" : h + "h " + m + "m";
    }

    private static int parseMinutes(String text, String original) {
        Matcher m = CLOCK.matcher(text);
        if (m.matches()) {
            return Math.addExact(Math.multiplyExact(Integer.parseInt(m.group(1)), 60), Integer.parseInt(m.group(2)));
        }
        m = DECIMAL_HOURS.matcher(text);
        if (m.matches()) {
            BigDecimal minutes = new BigDecimal(m.group(1)).multiply(SIXTY);
            if (minutes.compareTo(BigDecimal.valueOf(MAX_MINUTES)) > 0) {
                throw tooLong(original);
            }
            return minutes.setScale(0, RoundingMode.CEILING).intValueExact();
        }
        m = UNITS.matcher(text);
        if (m.matches() && (m.group(1) != null || m.group(2) != null) && text.matches(".*[hm].*")) {
            int hours = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
            int mins = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            return Math.addExact(Math.multiplyExact(hours, 60), mins);
        }
        throw new InvalidDurationException("Couldn't read \"" + original.strip() + "\". Try 1.5, 1:30 or 90m");
    }

    private static int validated(int minutes, String original) {
        if (minutes <= 0) {
            throw new InvalidDurationException("Duration must be more than zero");
        }
        if (minutes > MAX_MINUTES) {
            throw tooLong(original);
        }
        return minutes;
    }

    private static InvalidDurationException tooLong(String original) {
        return new InvalidDurationException("\"" + original.strip() + "\" is more than 24 hours");
    }
}
