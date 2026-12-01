package com.gymflow.backend;

import com.gymflow.backend.service.MembershipDateCalculator;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MembershipDateCalculatorTest {

    private final MembershipDateCalculator calculator = new MembershipDateCalculator();

    @Test
    void oneMonthFromFirstEndsOnLastDayOfMonth() {
        assertThat(calculator.endDate(LocalDate.of(2026, 1, 1), 1))
                .isEqualTo(LocalDate.of(2026, 1, 31));
    }

    @Test
    void monthlyFromJanuary31ClampsToFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2026, 1, 31), 1))
                .isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void monthlyFromJanuary30ClampsToFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2026, 1, 30), 1))
                .isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void monthlyFromJanuary29ClampsToFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2026, 1, 29), 1))
                .isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void monthlyFromJanuary28EndsOnFebruary27() {
        assertThat(calculator.endDate(LocalDate.of(2026, 1, 28), 1))
                .isEqualTo(LocalDate.of(2026, 2, 27));
    }

    @Test
    void leapYearFebruaryIsHandled() {
        assertThat(calculator.endDate(LocalDate.of(2028, 1, 31), 1))
                .isEqualTo(LocalDate.of(2028, 2, 29));
    }

    @Test
    void annualFromLeapDayClampsToFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2028, 2, 29), 12))
                .isEqualTo(LocalDate.of(2029, 2, 28));
    }

    @Test
    void quarterlyFromNovember30EndsOnFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2026, 11, 30), 3))
                .isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void halfYearlyFromAugust31EndsOnFebruary28() {
        assertThat(calculator.endDate(LocalDate.of(2026, 8, 31), 6))
                .isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void earlyRenewalStartsTheDayAfterExistingExpiry() {
        LocalDate today = LocalDate.of(2026, 11, 27);
        assertThat(calculator.renewalStart(today, LocalDate.of(2026, 12, 19)))
                .isEqualTo(LocalDate.of(2026, 12, 20));
    }

    @Test
    void renewalOnExpiryDayStillStartsTomorrow() {
        LocalDate today = LocalDate.of(2026, 11, 27);
        assertThat(calculator.renewalStart(today, today))
                .isEqualTo(LocalDate.of(2026, 11, 28));
    }

    @Test
    void renewalAfterExpiryStartsTodayWithoutBackfilling() {
        LocalDate today = LocalDate.of(2026, 11, 27);
        assertThat(calculator.renewalStart(today, LocalDate.of(2026, 11, 17)))
                .isEqualTo(today);
    }

    @Test
    void renewalWithoutHistoryStartsToday() {
        assertThat(calculator.renewalStart(LocalDate.of(2026, 11, 27), null))
                .isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void rejectsInvalidDuration() {
        assertThatThrownBy(() -> calculator.endDate(LocalDate.of(2026, 1, 1), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
