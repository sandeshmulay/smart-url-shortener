package com.linksnap.linksnap.analytics;

import com.linksnap.linksnap.config.AnalyticsProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes click events older than {@code app.analytics.retention-days}, on the schedule of
 * {@code app.analytics.retention-cleanup-cron} (UTC; {@code -} turns it off).
 *
 * <p>Only the click details go: each link's {@code clickCount}, and so {@code totalClicks}
 * in its statistics, is never reduced. Rows are deleted in batches, each in its own short
 * transaction, so clicks keep being recorded while a large backlog is removed. If several
 * instances run the job at once they simply share the work: deleting is idempotent. A
 * failure is logged and the next run tries again.
 */
@Component
public class ClickEventRetention {

    private static final Logger log = LoggerFactory.getLogger(ClickEventRetention.class);

    static final int BATCH_SIZE = 10_000;

    private final ClickEventRepository repository;

    private final Duration retention;

    private final Clock clock;

    public ClickEventRetention(ClickEventRepository repository, AnalyticsProperties properties, Clock clock) {
        this.repository = repository;
        this.retention = Duration.ofDays(properties.retentionDays());
        this.clock = clock;
    }

    /**
     * Deletes every event that happened more than the retention period ago.
     *
     * @return the number of events deleted (0 if the cleanup failed)
     */
    @Scheduled(cron = "${app.analytics.retention-cleanup-cron:0 30 3 * * *}", zone = "UTC")
    public long deleteExpiredClickEvents() {
        Instant cutoff = clock.instant().minus(retention);
        long deleted = 0;
        try {
            int batch;
            do {
                batch = repository.deleteBatchOlderThan(cutoff, BATCH_SIZE);
                deleted += batch;
            } while (batch == BATCH_SIZE);
        } catch (RuntimeException exception) {
            log.warn("Click retention cleanup failed after deleting {} event(s) older than {}; "
                    + "the next run will try again", deleted, cutoff, exception);
            return 0;
        }
        log.info("Click retention cleanup deleted {} event(s) older than {} ({} days)",
                deleted, cutoff, retention.toDays());
        return deleted;
    }
}
