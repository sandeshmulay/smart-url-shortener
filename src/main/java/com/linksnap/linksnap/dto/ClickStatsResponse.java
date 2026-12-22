package com.linksnap.linksnap.dto;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Statistics of one short link.
 *
 * @param shortCode    the link
 * @param totalClicks  all clicks by people since the link was created (its {@code clickCount}),
 *                     independent of the period and of how long click details are kept
 * @param days         length of the period, in days, ending today (UTC)
 * @param from         first day of the period (UTC)
 * @param to           last day of the period: today (UTC)
 * @param clicksPerDay one entry per day of the period, oldest first, days without clicks
 *                     included with 0
 * @param topReferrers referring domains in the period, most clicks first; {@code null} value
 *                     for direct visits
 * @param browsers     browser families in the period, most clicks first
 * @param devices      device types in the period, most clicks first
 * @param countries    countries in the period, most clicks first; {@code null} value when unknown
 */
public record ClickStatsResponse(
        String shortCode,
        long totalClicks,
        int days,
        LocalDate from,
        LocalDate to,
        List<DailyClicks> clicksPerDay,
        List<ValueCount> topReferrers,
        List<ValueCount> browsers,
        List<ValueCount> devices,
        List<ValueCount> countries
) {

    /** Clicks on one day (UTC). */
    public record DailyClicks(LocalDate date, long clicks) {
    }

    /** Clicks with one value of a breakdown, such as browser {@code Chrome}. */
    public record ValueCount(@Nullable String value, long clicks) {
    }
}
