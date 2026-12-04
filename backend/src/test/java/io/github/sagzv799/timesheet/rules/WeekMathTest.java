package io.github.sagzv799.timesheet.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WeekMathTest {

    @ParameterizedTest(name = "{0} is in the week starting {1}")
    @CsvSource({
            "2026-12-07, 2026-12-07", // Monday is its own week start
            "2026-12-09, 2026-12-07", // Wednesday
            "2026-12-13, 2026-12-07", // Sunday still belongs to the week before it
            "2026-12-14, 2026-12-14", // next Monday
            "2026-01-01, 2025-12-29", // New Year's Day (Thursday) is in a week that starts last year
            "2026-12-31, 2026-12-28", // and New Year's Eve is in a week that ends next year
            "2024-02-29, 2024-02-26", // leap day
    })
    void weekStartIsTheMondayOnOrBefore(LocalDate date, LocalDate expectedMonday) {
        assertThat(WeekMath.weekStart(date)).isEqualTo(expectedMonday);
    }

    @Test
    void weekEndIsTheSunday() {
        assertThat(WeekMath.weekEnd(LocalDate.of(2026, 12, 9))).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(WeekMath.weekEnd(LocalDate.of(2026, 12, 28))).isEqualTo(LocalDate.of(2027, 1, 3));
    }

    @Test
    void weekHasSevenDaysMondayFirst() {
        var days = WeekMath.daysOfWeek(LocalDate.of(2026, 12, 31));
        assertThat(days).hasSize(7);
        assertThat(days.getFirst()).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(days.getFirst().getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(days.getLast()).isEqualTo(LocalDate.of(2027, 1, 3));
    }

    @Test
    void year2026HasAWeek53AndItSpansNewYear() {
        // 2026 starts on a Thursday, so it has 53 ISO weeks; the last one runs into 2027.
        var mondays = WeekMath.weekStartsCovering(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        assertThat(mondays).hasSize(53);
        assertThat(mondays.getFirst()).isEqualTo(LocalDate.of(2025, 12, 29));
        assertThat(mondays.getLast()).isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    void aMonthIncludesWeeksThatOnlyPartlyOverlapIt() {
        // December 2026 starts on a Tuesday and ends on a Thursday.
        assertThat(WeekMath.weekStartsCovering(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .containsExactly(
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 7),
                        LocalDate.of(2026, 12, 14),
                        LocalDate.of(2026, 12, 21),
                        LocalDate.of(2026, 12, 28));
    }

    @Test
    void singleDayRangeIsOneWeek() {
        assertThat(WeekMath.weekStartsCovering(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)))
                .containsExactly(LocalDate.of(2026, 12, 7));
    }

    @Test
    void backwardsRangeIsRejected() {
        assertThatThrownBy(() -> WeekMath.weekStartsCovering(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyMondaysAreWeekStarts() {
        assertThat(WeekMath.isWeekStart(LocalDate.of(2026, 12, 7))).isTrue();
        assertThat(WeekMath.isWeekStart(LocalDate.of(2026, 12, 8))).isFalse();
    }
}
