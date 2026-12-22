package com.linksnap.linksnap.analytics;

import com.linksnap.linksnap.dto.ClickStatsResponse;
import com.linksnap.linksnap.dto.ClickStatsResponse.DailyClicks;
import com.linksnap.linksnap.dto.ClickStatsResponse.ValueCount;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.InvalidFieldException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds a link's statistics from {@code click_events}.
 *
 * <p>The period is the last {@code days} calendar days in UTC, today included, so
 * {@code days=1} means today so far. Every query filters on the link and the period, which
 * the {@code (short_url_id, clicked_at)} index serves; aggregation happens in PostgreSQL and
 * only the small results are transferred. Plain SQL is used because the breakdowns are
 * reports, not entities.
 */
@Component
public class ClickStatistics {

    public static final String DAYS_FIELD = "days";
    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 365;
    public static final String DAYS_INVALID = "days must be a whole number from 1 to " + MAX_DAYS;

    /** Entries per breakdown. */
    public static final int TOP = 10;

    private static final Pattern DIGITS = Pattern.compile("\\d{1,3}");

    /** The breakdowns; columns come only from this enum, never from a request. */
    private enum Breakdown {
        REFERRER("referrer_domain"),
        BROWSER("browser"),
        DEVICE("device_type"),
        COUNTRY("country_code");

        private final String sql;

        Breakdown(String column) {
            this.sql = "select " + column + " as value, count(*) as clicks from click_events "
                    + "where short_url_id = ? and clicked_at >= ? and clicked_at < ? "
                    + "group by " + column + " order by clicks desc, value asc nulls last limit " + TOP;
        }
    }

    private static final String CLICKS_PER_DAY_SQL =
            "select (clicked_at at time zone 'UTC')::date as day, count(*) as clicks from click_events "
                    + "where short_url_id = ? and clicked_at >= ? and clicked_at < ? "
                    + "group by day";

    private final JdbcTemplate jdbc;

    private final Clock clock;

    public ClickStatistics(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Parses the {@code days} request parameter.
     *
     * @param days null or a whole number from 1 to {@value #MAX_DAYS}
     * @return the number of days, {@value #DEFAULT_DAYS} if none was given
     * @throws InvalidFieldException on field {@value #DAYS_FIELD} for any other value
     */
    public static int parseDays(@Nullable String days) {
        if (days == null) {
            return DEFAULT_DAYS;
        }
        String value = days.strip();
        if (!DIGITS.matcher(value).matches()) {
            throw new InvalidFieldException(DAYS_FIELD, DAYS_INVALID);
        }
        int parsed = Integer.parseInt(value);
        if (parsed < 1 || parsed > MAX_DAYS) {
            throw new InvalidFieldException(DAYS_FIELD, DAYS_INVALID);
        }
        return parsed;
    }

    /** Statistics of {@code link} for the last {@code days} days (1 to {@value #MAX_DAYS}). */
    @Transactional(readOnly = true)
    public ClickStatsResponse forLink(ShortUrl link, int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("days out of range: " + days);
        }
        LocalDate to = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate from = to.minusDays(days - 1L);
        Object[] period = {
                link.getId(),
                from.atStartOfDay().atOffset(ZoneOffset.UTC),
                to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)};

        return new ClickStatsResponse(
                link.getShortCode(),
                link.getClickCount(),
                days,
                from,
                to,
                clicksPerDay(from, to, period),
                top(Breakdown.REFERRER, period),
                top(Breakdown.BROWSER, period),
                top(Breakdown.DEVICE, period),
                top(Breakdown.COUNTRY, period));
    }

    private List<DailyClicks> clicksPerDay(LocalDate from, LocalDate to, Object[] period) {
        Map<LocalDate, Long> counted = new HashMap<>();
        jdbc.query(CLICKS_PER_DAY_SQL, row -> {
            counted.put(row.getObject("day", LocalDate.class), row.getLong("clicks"));
        }, period);

        List<DailyClicks> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.add(new DailyClicks(day, counted.getOrDefault(day, 0L)));
        }
        return days;
    }

    private List<ValueCount> top(Breakdown breakdown, Object[] period) {
        return jdbc.query(breakdown.sql,
                (row, rowNumber) -> new ValueCount(row.getString("value"), row.getLong("clicks")),
                period);
    }
}
