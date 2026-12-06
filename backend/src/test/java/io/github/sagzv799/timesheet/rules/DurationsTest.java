package io.github.sagzv799.timesheet.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DurationsTest {

    @ParameterizedTest(name = "\"{0}\" is {1} minutes")
    @CsvSource(delimiter = '|', value = {
            // decimal hours; a bare number means hours
            "1.5      | 90",
            ".75      | 45",
            "0.25     | 15",
            "8        | 480",
            "2h       | 120",
            "1.5h     | 90",
            // clock style
            "1:30     | 90",
            "0:45     | 45",
            "10:00    | 600",
            // explicit units
            "90m      | 90",
            "45m      | 45",
            "1h30m    | 90",
            "1h30     | 90",
            "1h 30m   | 90",
            "' 2H '   | 120",
            // the limit itself is fine
            "24       | 1440",
            "24:00    | 1440",
    })
    void readsWhatPeopleType(String input, int expectedMinutes) {
        assertThat(Durations.parse(input)).isEqualTo(expectedMinutes);
    }

    @ParameterizedTest(name = "\"{0}\" rounds up to {1} minutes")
    @CsvSource(delimiter = '|', value = {
            "1m      | 15",   // a started quarter is a billed quarter
            "5m      | 15",
            "15m     | 15",   // already on the boundary: unchanged
            "16m     | 30",
            "1:05    | 75",
            "1.1     | 75",   // 66 minutes
            "0.1     | 15",   // exactly 6 minutes: no floating-point fuzz
            "1.01    | 75",   // 60.6 minutes
            "23:59   | 1440", // rounds up to exactly 24h, which is allowed
    })
    void roundsUpToTheNextQuarterHour(String input, int expectedMinutes) {
        assertThat(Durations.parse(input)).isEqualTo(expectedMinutes);
    }

    @ParameterizedTest(name = "\"{0}\" is rejected")
    @ValueSource(strings = {"0", "0:00", "0m", "0.0"})
    void zeroIsRejected(String input) {
        assertThatThrownBy(() -> Durations.parse(input))
                .isInstanceOf(InvalidDurationException.class)
                .hasMessageContaining("more than zero");
    }

    @ParameterizedTest(name = "\"{0}\" is rejected")
    @ValueSource(strings = {"25", "24.25", "24:15", "1441m", "90", "25h", "99999999999999"})
    void moreThanADayIsRejected(String input) {
        // "90" is the classic slip: someone meant 90 minutes but a bare number is hours.
        assertThatThrownBy(() -> Durations.parse(input))
                .isInstanceOf(InvalidDurationException.class);
    }

    @ParameterizedTest(name = "\"{0}\" is rejected")
    @ValueSource(strings = {"-1", "-0:30", "abc", "1.5.5", "1:75", "1:5", "h", "m", "1,5", "1h30x", "1e2", "½",
            "99999999999:00", "99999999999h", "99999999999m"})
    void nonsenseIsRejected(String input) {
        assertThatThrownBy(() -> Durations.parse(input)).isInstanceOf(InvalidDurationException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void blankIsRejected(String input) {
        assertThatThrownBy(() -> Durations.parse(input))
                .isInstanceOf(InvalidDurationException.class)
                .hasMessageContaining("Enter a duration");
    }

    @Test
    void minutesBecomeHoursWithTwoDecimals() {
        assertThat(Durations.toHours(90)).isEqualByComparingTo(new BigDecimal("1.50"));
        assertThat(Durations.toHours(15)).isEqualByComparingTo(new BigDecimal("0.25"));
        assertThat(Durations.toHours(45)).isEqualByComparingTo(new BigDecimal("0.75"));
        assertThat(Durations.toHours(2400)).isEqualByComparingTo(new BigDecimal("40.00"));
        assertThat(Durations.toHours(90).scale()).isEqualTo(2);
    }

    @Test
    void minutesFormatAsHoursAndMinutes() {
        assertThat(Durations.format(90)).isEqualTo("1h 30m");
        assertThat(Durations.format(15)).isEqualTo("15m");
        assertThat(Durations.format(600)).isEqualTo("10h");
        assertThat(Durations.format(0)).isEqualTo("0h");
        assertThat(Durations.format(1395)).isEqualTo("23h 15m");
    }

    /** The edit form fills the duration box with the displayed value, so every one must read back. */
    @Test
    void everyDisplayedDurationReadsBackAsTheSameMinutes() {
        for (int minutes = Durations.INCREMENT_MINUTES; minutes <= Durations.MAX_MINUTES; minutes += Durations.INCREMENT_MINUTES) {
            assertThat(Durations.parse(Durations.format(minutes))).as(Durations.format(minutes)).isEqualTo(minutes);
        }
    }
}
