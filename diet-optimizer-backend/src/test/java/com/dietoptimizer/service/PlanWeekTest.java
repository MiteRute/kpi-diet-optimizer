package com.dietoptimizer.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PlanWeekTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "2026-11-30, 2026-11-30", // Monday stays
            "2026-12-02, 2026-11-30", // Wednesday
            "2026-12-04, 2026-11-30", // Friday
            "2026-12-05, 2026-11-30", // Saturday
            "2026-12-06, 2026-11-30", // Sunday
            "2027-01-01, 2026-12-28"  // across the year boundary
    })
    @DisplayName("Normalizes any requested date to the Monday of its week")
    void shouldNormalizeToMonday(LocalDate date, LocalDate expectedMonday) {
        assertThat(PlanWeek.mondayOf(date)).isEqualTo(expectedMonday);
        assertThat(PlanWeek.resolveStart(date, LocalDate.of(2020, 1, 1))).isEqualTo(expectedMonday);
    }

    @ParameterizedTest(name = "today {0} -> {1}")
    @CsvSource({
            "2026-11-30, 2026-11-30", // Monday -> this week
            "2026-12-03, 2026-11-30", // Thursday -> this week
            "2026-12-04, 2026-11-30", // Friday -> this week
            "2026-12-05, 2026-12-07", // Saturday -> next Monday
            "2026-12-06, 2026-12-07", // Sunday -> next Monday
            "2026-12-27, 2026-12-28"  // Sunday before New Year -> next Monday
    })
    @DisplayName("Without a requested date: weekdays use this Monday, weekends use the next Monday")
    void shouldPickDefaultWeekStart(LocalDate today, LocalDate expected) {
        assertThat(PlanWeek.defaultStart(today)).isEqualTo(expected);
        assertThat(PlanWeek.resolveStart(null, today)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Legacy plans that started mid-week belong to the week of their Monday")
    void shouldMatchSameWeekIncludingLegacyMidWeekStarts() {
        LocalDate monday = LocalDate.of(2026, 11, 30);
        assertThat(PlanWeek.sameWeek(LocalDate.of(2026, 11, 30), monday)).isTrue();
        assertThat(PlanWeek.sameWeek(LocalDate.of(2026, 12, 6), monday)).isTrue();
        assertThat(PlanWeek.sameWeek(LocalDate.of(2026, 12, 7), monday)).isFalse();
        assertThat(PlanWeek.sameWeek(LocalDate.of(2026, 11, 29), monday)).isFalse();
        assertThat(PlanWeek.sameWeek(null, monday)).isFalse();
    }
}
