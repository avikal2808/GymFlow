package com.gymflow.backend.service;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Calendar-month membership arithmetic.
 *
 * <p>Rules locked with the frontend contract:</p>
 * <ul>
 *   <li>A period of N months starting on day D ends on D.plusMonths(N).minusDays(1)
 *       (inclusive), so an annual plan has exactly 12 calendar months, not 360/365 days.</li>
 *   <li>An early renewal starts the day after the latest existing expiry and therefore
 *       preserves the member's renewal date without a gap.</li>
 *   <li>A renewal after expiry starts today; missed days are never back-filled.</li>
 * </ul>
 */
@Component
public class MembershipDateCalculator {

    public LocalDate endDate(LocalDate startDate, int durationMonths) {
        if (startDate == null) {
            throw new IllegalArgumentException("Start date is required");
        }
        if (durationMonths < 1) {
            throw new IllegalArgumentException("Duration must be at least one month");
        }
        LocalDate nominal = startDate.plusMonths(durationMonths);
        // If the start day does not exist in the target month (e.g. 31 January + 1
        // month), java.time clamps to the month end. The inclusive end is then that
        // clamped last day (28 February), not the day before it (27 February).
        return startDate.getDayOfMonth() > nominal.lengthOfMonth()
                ? nominal
                : nominal.minusDays(1);
    }

    /**
     * @param today      business date in the gym timezone
     * @param latestEnd  latest non-cancelled membership end date for the member, or null
     */
    public LocalDate renewalStart(LocalDate today, LocalDate latestEnd) {
        if (latestEnd != null && !latestEnd.isBefore(today)) {
            return latestEnd.plusDays(1);
        }
        return today;
    }

    public long daysRemaining(LocalDate today, LocalDate endDate) {
        return ChronoUnit.DAYS.between(today, endDate);
    }

    public boolean isExpiringSoon(LocalDate today, LocalDate endDate, int windowDays) {
        long days = daysRemaining(today, endDate);
        return days >= 0 && days <= windowDays;
    }
}
