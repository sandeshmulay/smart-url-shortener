package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;

import com.linksnap.linksnap.analytics.ClickEventRetention;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The retention cleanup against PostgreSQL. Its schedule is disabled in tests, so it is
 * called directly; it uses the default retention of 90 days.
 */
@IntegrationTest
class ClickEventRetentionIntegrationTest {

    @Autowired
    private ClickEventRetention retention;

    @Autowired
    private UrlRepository urlRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void deletesOnlyEventsOlderThan90DaysAndKeepsClickCounts() {
        Instant now = Instant.now();
        ShortUrl first = saveLink("ret001", 500L);
        ShortUrl second = saveLink("ret002", 7L);
        insert(first, now.minus(400, ChronoUnit.DAYS));
        insert(first, now.minus(Duration.ofDays(90).plusMinutes(5)));
        insert(first, now.minus(Duration.ofDays(90).minusMinutes(5)));
        insert(first, now.minus(1, ChronoUnit.DAYS));
        insert(second, now.minus(91, ChronoUnit.DAYS));
        insert(second, now);

        long deleted = retention.deleteExpiredClickEvents();

        assertThat(deleted).as("at least this test's three old events").isGreaterThanOrEqualTo(3);
        assertThat(eventAges(first)).as("days ago, of the events kept").containsExactly(89, 1);
        assertThat(eventAges(second)).containsExactly(0);
        assertThat(jdbc.queryForObject("select count(*) from click_events where clicked_at < ?", Long.class,
                OffsetDateTime.ofInstant(now.minus(90, ChronoUnit.DAYS), ZoneOffset.UTC))).isZero();
        assertThat(urlRepository.findByShortCode("ret001").orElseThrow().getClickCount()).isEqualTo(500L);
        assertThat(urlRepository.findByShortCode("ret002").orElseThrow().getClickCount()).isEqualTo(7L);
    }

    @Test
    void runningAgainFindsNothingLeftToDelete() {
        ShortUrl link = saveLink("ret003", 1L);
        insert(link, Instant.now().minus(200, ChronoUnit.DAYS));
        retention.deleteExpiredClickEvents();

        assertThat(retention.deleteExpiredClickEvents()).isZero();
    }

    private ShortUrl saveLink(String code, long clickCount) {
        ShortUrl link = new ShortUrl("https://example.com/" + code, code, Instant.now().minus(500, ChronoUnit.DAYS));
        link.setClickCount(clickCount);
        return urlRepository.save(link);
    }

    private void insert(ShortUrl link, Instant clickedAt) {
        jdbc.update("insert into click_events (short_url_id, clicked_at, browser, device_type, os) "
                        + "values (?, ?, 'Chrome', 'Desktop', 'Windows')",
                link.getId(), OffsetDateTime.ofInstant(clickedAt, ZoneOffset.UTC));
    }

    /** Whole days since each of the link's events, newest last. */
    private List<Integer> eventAges(ShortUrl link) {
        return jdbc.queryForList(
                "select extract(day from now() - clicked_at)::int from click_events "
                        + "where short_url_id = ? order by clicked_at", Integer.class, link.getId());
    }
}
